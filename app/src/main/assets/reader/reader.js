/*
 * Glowhoo Reader 読書画面のエンジン
 *
 * 本のすべての章（spine）を1つの文書につなげ、CSSの段組み（multi-column）で1画面＝1段に区切る。
 *   横書き：段は右へ並ぶ。translateX で1画面ずつずらす
 *   縦書き：段は下へ並ぶ（vertical-rl の段組みは行の向き＝下方向に段が増える）。translateY で1画面ずつずらす
 * 見開き（横向きの広い画面。22）：1ページは画面の半分（PW）の幅で、2ページずつ送る。page は見開きの最初のページ（偶数）。
 *   横書き：段は右へ並び、左のページが先。translateX で PW ずつずらす
 *   縦書き：段組みの折り返し（column-wrap）で、1段ごとに左へ並べ、右のページが先。translateX で右へ PW ずつずらす
 *   章の始まりは見開きの最初のページ（縦書きは右、横書きは左）にそろえ、合わないときは空白のページ（gh-blank）を入れる
 * ページ送りのスライドはアプリ側（PageView）が画面の写しを使って行う。
 * 位置は {spine: 章, offset: 章の本文の何文字目か} で表し、文字サイズを変えても同じ場所に戻れるようにする。
 */
(function () {
  'use strict';

  var XLINK = 'http://www.w3.org/1999/xlink';
  var OPS = 'http://www.idpf.org/2007/ops';

  function post(ev, obj) {
    try { window.GHNative.post(ev, JSON.stringify(obj || {})); } catch (e) { /* ignore */ }
  }
  window.addEventListener('error', function (e) {
    post('log', { msg: String(e.message) + ' ' + (e.filename || '') + ':' + (e.lineno || '') });
  });

  var cfg = null, S = null, vertical = false;
  var W = 0, H = 0, page = 0, total = 1;
  var spread = false, PW = 0;   // 見開きか、1ページの幅（見開きでなければ W）
  var blankPages = new Set();   // 章の始まりをそろえるために入れた空白のページ
  var textNodes = [];      // {n: Text, spine, start}
  var secStarts = [];      // 章ごとの最初のページ
  var imagePages = new Set(); // 絵だけのページ（ページ番号を出さない）
  var spineMap = new Map(); // デコード済みのパス -> 章番号
  var ready = false, layoutSeq = 0, marks = new Set(), tocRaw = null, curLoc = null;
  var markLocs = [], markPages = []; // しおりの位置と、今の組み方でのページ
  var keepLocs = null;         // 組み直す前に見えていたしおりの位置（向きを変えたときだけ）
  var chapterStarts = []; // 目次の各項目が始まるページ（小さい順。同じページは1つ）。章の残りページを数えるのに使う
  var range = document.createRange();
  var fontReady = Promise.resolve();

  function $(id) { return document.getElementById(id); }
  // 読み込みの各段階にかかった時間（ページを読み込み始めてからのミリ秒）をログに出す
  // 段階ごとに、上の端の読み込みの線をどこまで伸ばすか（実機で測った時間の割合に合わせてある）
  var PROGRESS = { fetch: 0.12, parse: 0.2, preload: 0.3, text: 0.36, 'css+images': 0.85, resources: 0.92 };
  function mark(name) {
    post('log', { msg: 'T ' + name + ' ' + Math.round(performance.now()) + 'ms' });
    if (PROGRESS[name]) post('progress', { p: PROGRESS[name] });
  }
  function abs(v, base) { try { return new URL(v, base).href; } catch (e) { return v; } }
  function decode(s) { try { return decodeURIComponent(s); } catch (e) { return s; } }
  function fetchText(u) {
    return fetch(u).then(function (r) { return r.ok ? r.text() : ''; }).catch(function () { return ''; });
  }
  function parseDoc(text, type) {
    if (!text) return null;
    var d = new DOMParser().parseFromString(text, type || 'application/xhtml+xml');
    if (d.getElementsByTagName('parsererror').length) d = new DOMParser().parseFromString(text, 'text/html');
    return d;
  }
  function cleanText(el) {
    var c = el.cloneNode(true);
    var rm = c.querySelectorAll('rt, rp');
    for (var i = 0; i < rm.length; i++) rm[i].parentNode.removeChild(rm[i]);
    return (c.textContent || '').replace(/\s+/g, ' ').trim();
  }

  // ---------------------------------------------------------------- 組み立て

  async function build() {
    var head = document.head, anchor = $('gh-override');
    var seen = new Set();
    cfg.spine.forEach(function (p, i) { spineMap.set(decode(new URL(p, cfg.base).pathname), i); });
    var urls = cfg.spine.map(function (p) { return new URL(p, cfg.base).href; });
    var texts = await Promise.all(urls.map(fetchText));
    mark('fetch');
    var frag = document.createDocumentFragment();

    for (var i = 0; i < urls.length; i++) {
      var url = urls[i], doc = parseDoc(texts[i]);
      if (!doc) continue;

      var styles = doc.querySelectorAll('link, style');
      for (var k = 0; k < styles.length; k++) {
        var el = styles[k], tag = el.localName.toLowerCase();
        if (tag === 'link') {
          if (!/stylesheet/i.test(el.getAttribute('rel') || '')) continue;
          var href = el.getAttribute('href');
          if (!href) continue;
          var a = abs(href, url);
          if (seen.has(a)) continue;
          seen.add(a);
          var l = document.createElement('link');
          l.rel = 'stylesheet';
          l.href = a;
          head.insertBefore(l, anchor);
        } else if (el.closest && !el.closest('body')) {
          var t = el.textContent || '';
          var key = url.replace(/[^/]*$/, '') + '\u0000' + t;
          if (seen.has(key)) continue;
          seen.add(key);
          var s = document.createElement('style');
          s.textContent = fixCss(t, url);
          head.insertBefore(s, anchor);
        }
      }

      var body = doc.body || doc.getElementsByTagName('body')[0];
      if (!body) continue;
      fixup(body, url, i);
      // 章ごとに元の <html> と <body> の形を再現する：
      //   section（元の html の class：vrtl / hltr など） > div.gh-body（元の body の class：p-text など） > 本文
      // 電書協の本は「.vrtl .start-3em」のように html の class で縦書き用・横書き用の指定を分けているので、
      // 本全体に1つの class を付けると、表紙（hltr）の横書き用の指定が縦書きの章にも効いてしまう
      var sec = document.createElement('section');
      sec.id = 'gh-s' + i;
      sec.setAttribute('data-spine', String(i));
      var htmlClass = doc.documentElement.getAttribute('class') || '';
      sec.className = ('gh-sec ' + (isFullImage(body) ? 'gh-fullimg ' : '') + htmlClass).trim();
      var inner = document.createElement('div');
      inner.className = ('gh-body ' + (body.getAttribute('class') || '')).trim();
      var bs = body.getAttribute('style');
      if (bs) inner.setAttribute('style', bs);
      var kids = Array.prototype.slice.call(body.childNodes);
      for (var j = 0; j < kids.length; j++) inner.appendChild(document.importNode(kids[j], true));
      sec.appendChild(inner);
      frag.appendChild(sec);
    }
    var end = document.createElement('div');
    end.id = 'gh-end';
    frag.appendChild(end);
    mark('parse');
    // 本文を入れる前に、フォントと本のCSSを読み込み終えておく。
    // 先に本文を入れると、仮のフォント・CSSで本全体を組み立てたあと、届いてからもう一度組み立て直すことになる（1回約0.5秒）
    await Promise.race([
      Promise.all([fontReady, stylesheetsLoaded()]),
      new Promise(function (res) { setTimeout(res, 5000); })
    ]);
    mark('preload');
    $('gh-root').replaceChildren(frag);
    mark('insert');
    collectText();
    mark('text');
  }

  // 本文の文字がなく、絵が1枚だけの章（表紙・口絵など）。余白なしで画面いっぱいに出す
  function isFullImage(body) {
    if (cleanText(body)) return false;
    var pics = body.querySelectorAll('img, svg');
    return pics.length === 1;
  }

  function fixCss(t, base) {
    return t
      .replace(/url\(\s*(['"]?)([^'")]+)\1\s*\)/g, function (m, q, p) {
        if (/^(data:|#)/i.test(p)) return m;
        return 'url("' + abs(p, base) + '")';
      })
      .replace(/@import\s+(['"])([^'"]+)\1/g, function (m, q, p) { return '@import url("' + abs(p, base) + '")'; });
  }

  /** 本から取り除く要素：スクリプトと、ほかの画面や部品を埋め込むもの */
  var UNSAFE_TAGS = ['script', 'iframe', 'frame', 'frameset', 'object', 'embed', 'applet', 'base', 'meta'];

  /**
   * 要素から、処理を動かせる属性を取り除く：onclick・onerror などの on〜 と、値が javascript: で始まるもの。
   * SVG のアニメーションで、リンクの行き先や on〜 を書き換えるもの（set・animate）は、その指定ごと外す
   */
  function stripScripts(e) {
    for (var a = e.attributes.length - 1; a >= 0; a--) {
      var at = e.attributes[a];
      if (/^on/i.test(at.localName) || /^\s*(javascript|vbscript):/i.test(at.value)) e.removeAttributeNode(at);
    }
    if (/^(set|animate)$/i.test(e.localName) && /href|^on/i.test(e.getAttribute('attributeName') || '')) e.removeAttribute('attributeName');
  }

  // 章をつなげても壊れないように、id・リンク・画像の場所を書き換える
  function fixup(body, url, i) {
    // 本の中の処理は動かさない。スクリプトと、ほかの画面を埋め込む要素は取り除く
    // （本の処理がアプリとのやりとりの窓口 GHNative を呼べないように。本からほかのサイトへの通信は、アプリの側で止めてある）
    UNSAFE_TAGS.forEach(function (tag) {
      var list = body.getElementsByTagName(tag);
      while (list.length) list[0].parentNode.removeChild(list[0]);
    });
    var all = body.getElementsByTagName('*');
    for (var k = 0; k < all.length; k++) {
      var e = all[k], ln = e.localName;
      stripScripts(e);
      // Calibre の表紙などは絵を画面いっぱいに引き伸ばす指定（none）なので、縦横比を保つ指定に直す
      if (ln === 'svg' && e.getAttribute('preserveAspectRatio') === 'none') e.setAttribute('preserveAspectRatio', 'xMidYMid meet');
      var id = e.getAttribute('id');
      if (id) e.setAttribute('id', 'gh' + i + '-' + id);
      var src = e.getAttribute('src');
      if (src && !/^data:/i.test(src)) {
        var absSrc = abs(src, url);
        e.setAttribute('src', absSrc);
        if (ln === 'img') {
          applyImageSize(e, absSrc);
          // 外字の画像（電書協の gaiji など）は、文字の色のインクとして描く（下の inkFilter）
          if (/gaiji/i.test(e.getAttribute('class') || '')) e.classList.add('gh-ink');
          // 絵のデコードが終わるまでその箇所を描かない（白いまま1コマ見えるのを防ぐ）
          e.setAttribute('decoding', 'sync');
        }
      }
      var poster = e.getAttribute('poster');
      if (poster) e.setAttribute('poster', abs(poster, url));
      var xh = e.getAttributeNS(XLINK, 'href'), h = e.getAttribute('href');
      var hv = xh != null ? xh : h;
      if (hv == null) continue;
      var out;
      if (ln === 'a') {
        var t = linkTarget(hv, url, i);
        if (t.id) e.setAttribute('data-gh-target', t.id);
        else if (t.ext) e.setAttribute('data-gh-ext', t.ext);
        out = '#';
      } else if (hv.charAt(0) === '#') {
        out = '#gh' + i + '-' + hv.slice(1);
      } else if (!/^data:/i.test(hv)) {
        out = abs(hv, url);
      } else {
        continue;
      }
      if (xh != null) e.setAttributeNS(XLINK, 'xlink:href', out);
      if (h != null) e.setAttribute('href', out);
    }
  }

  // アプリが調べておいた挿絵の大きさを width/height に書いておく。
  // こうするとブラウザは絵が読み込まれる前から枠の大きさが分かり、待たずにページを割れる
  function applyImageSize(img, absSrc) {
    if (img.getAttribute('width') && img.getAttribute('height')) {
      img.setAttribute('data-gh-sized', '1');
      return;
    }
    var sizes = cfg.imageSizes || {};
    var key;
    try {
      // アドレスの頭（/book/<本ごとの印>/）を外して、ZIPの中のパスにする
      var basePath = decode(new URL(cfg.base).pathname);
      key = decode(new URL(absSrc).pathname);
      if (key.indexOf(basePath) !== 0) return;
      key = key.slice(basePath.length);
    } catch (e) { return; }
    var wh = sizes[key];
    if (!wh) return;
    img.setAttribute('width', String(wh[0]));
    img.setAttribute('height', String(wh[1]));
    img.setAttribute('data-gh-sized', '1');
  }

  function linkTarget(href, url, i) {
    if (href.charAt(0) === '#') return { id: 'gh' + i + '-' + decode(href.slice(1)) };
    var u;
    try { u = new URL(href, url); } catch (e) { return {}; }
    if (u.origin === location.origin) {
      var j = spineMap.get(decode(u.pathname));
      if (j === undefined) return {};
      return { id: u.hash ? 'gh' + j + '-' + decode(u.hash.slice(1)) : 'gh-s' + j };
    }
    if (/^(https?|mailto):$/.test(u.protocol)) return { ext: u.href };
    return {};
  }

  function collectText() {
    textNodes = [];
    var secs = document.querySelectorAll('#gh-root > section.gh-sec');
    for (var s = 0; s < secs.length; s++) {
      var spine = +secs[s].getAttribute('data-spine'), off = 0;
      var w = document.createTreeWalker(secs[s], NodeFilter.SHOW_TEXT, {
        acceptNode: function (n) {
          var p = n.parentNode;
          if (p && /^(rt|rp|style|title)$/i.test(p.localName)) return NodeFilter.FILTER_REJECT;
          return /\S/.test(n.data) ? NodeFilter.FILTER_ACCEPT : NodeFilter.FILTER_SKIP;
        }
      });
      var n;
      while ((n = w.nextNode())) {
        nodeIndex.set(n, textNodes.length);
        textNodes.push({ n: n, spine: spine, start: off });
        off += n.data.length;
      }
    }
  }
  var nodeIndex = new Map(); // 本文の文字のノード → textNodes の番号

  // ---------------------------------------------------------------- 表示設定

  // 明るいテーマは、本文を白地に黒の字で組み、手前に色のフィルターを重ねて紙と字の色にする。
  // 絵の白い地も紙の色になじみ、テーマを変えてもフィルターの色が変わるだけで済む。
  // 暗いテーマ（反転）は、絵がネガにならないようにフィルターを使わず、紙と字の色で直接組む
  function paperInk() {
    var rgb = rgbOf(S.bg);
    var dark = 0.2126 * rgb[0] + 0.7152 * rgb[1] + 0.0722 * rgb[2] < 128;
    return dark ? { bg: S.bg, fg: S.fg, dark: true } : { bg: '#ffffff', fg: '#000000', dark: false };
  }

  function rgbOf(c) { return [1, 3, 5].map(function (i) { return parseInt(c.substr(i, 2), 16); }); }

  /** 白→紙の色、黒→字の色にする2枚。(紙−字)÷(1−字) を掛けてから、字の色をスクリーンで足す */
  function tint(dark) {
    var bg = rgbOf(S.bg), fg = rgbOf(S.fg);
    var mul = bg.map(function (v, i) { return Math.round(255 * Math.max(0, v - fg[i]) / (255 - fg[i])); });
    [['gh-tint-mul', 'multiply', mul], ['gh-tint-add', 'screen', fg]].forEach(function (t) {
      var el = $(t[0]);
      if (!el) {
        el = document.createElement('div');
        el.id = t[0];
        document.body.appendChild(el);
      }
      el.style.cssText = 'position:fixed;left:0;top:0;right:0;bottom:0;z-index:40;margin:0;pointer-events:none;' +
        'mix-blend-mode:' + t[1] + ';background:rgb(' + t[2].join(',') + ');' + (dark ? 'display:none;' : '');
    });
  }

  function applyCss() {
    var base = paperInk();
    var mt = S.mt, mb = S.mb, ms = S.ms;
    var cw = Math.max(50, PW - 2 * ms), ch = Math.max(50, H - mt - mb);
    var wm = vertical ? 'vertical-rl' : 'horizontal-tb';
    var colW = vertical ? ch : cw;
    var gap = vertical ? (mt + mb) : (2 * ms);
    var lh = S.lineHeight;
    var fs = (18 * S.fontScale / 100).toFixed(2);
    var css = '' +
      '@font-face{font-family:"gh-main";src:url("' + S.fontUrl + '");font-display:block;}\n' +
      'html{writing-mode:' + wm + ' !important;-webkit-writing-mode:' + wm + ' !important;font-size:' + fs + 'px !important;' +
      'background:' + base.bg + ' !important;color:' + base.fg + ' !important;overflow:hidden !important;margin:0 !important;padding:0 !important;' +
      'width:' + W + 'px !important;height:' + H + 'px !important;max-width:none !important;max-height:none !important;' +
      '-webkit-text-size-adjust:100%;-webkit-tap-highlight-color:transparent;}\n' +
      'body{margin:0 !important;padding:0 !important;border:0 !important;background:transparent !important;color:inherit !important;' +
      'overflow:visible !important;writing-mode:inherit !important;-webkit-writing-mode:inherit !important;' +
      'font-family:"gh-main",' + S.generic + ' !important;width:auto !important;height:auto !important;' +
      'max-width:none !important;max-height:none !important;columns:auto !important;}\n' +
      '#gh-root{box-sizing:border-box !important;display:block !important;width:' + W + 'px !important;height:' + H + 'px !important;margin:0 !important;' +
      'padding:' + mt + 'px ' + ms + 'px ' + mb + 'px ' + ms + 'px !important;column-fill:auto !important;column-width:' + colW + 'px !important;' +
      'column-gap:' + gap + 'px !important;column-count:auto !important;writing-mode:inherit !important;-webkit-writing-mode:inherit !important;' +
      // 縦書きの見開き：1段の高さ＝画面の高さのまま、段の並びを1段ごとに折り返して左へ並べる（行の幅＝1ページの本文の幅）
      (spread && vertical ? 'column-wrap:wrap !important;column-height:' + cw + 'px !important;row-gap:' + (2 * ms) + 'px !important;' : '') +
      'line-height:' + lh + ' !important;visibility:hidden;}\n' +
      'html.gh-ready #gh-root{visibility:visible;}\n' +
      '#gh-root>section.gh-sec{display:block !important;writing-mode:inherit !important;-webkit-writing-mode:inherit !important;' +
      'margin:0 !important;padding:0 !important;width:auto !important;height:auto !important;max-width:none !important;max-height:none !important;' +
      'break-before:column;}\n' +
      // 見開きで章の始まりをそろえるための、空白のページ
      '#gh-root>div.gh-blank{display:block !important;break-before:column;margin:0 !important;padding:0 !important;' + (vertical ? 'width:1px;height:auto;' : 'height:1px;width:auto;') + '}\n' +
      // 元の body にあたる箱。箱としての大きさや余白は持たせず、書字方向はページ全体に合わせる
      '#gh-root>section.gh-sec>div.gh-body{display:block !important;writing-mode:inherit !important;-webkit-writing-mode:inherit !important;' +
      'margin:0 !important;padding:0 !important;width:auto !important;height:auto !important;max-width:none !important;max-height:none !important;}\n' +
      // 本のCSSの「.vrtl { font-family: … }」などが章の箱に効くと、設定したフォントが使われなくなるので、
      // 章の箱と元の body にあたる箱は、必ず設定したフォントを受け継ぐ（本文の中の書体指定はそのまま）
      '#gh-root>section.gh-sec,#gh-root>section.gh-sec>div.gh-body{font-family:inherit !important;}\n' +
      '#gh-root p,#gh-root div,#gh-root li,#gh-root blockquote,#gh-root dd,#gh-root dt{line-height:' + lh + ' !important;}\n' +
      '#gh-root img{max-width:' + cw + 'px !important;max-height:' + ch + 'px !important;object-fit:contain !important;break-inside:avoid;}\n' +
      '#gh-root svg[width="100%"],#gh-root svg[height="100%"]{width:' + cw + 'px !important;height:' + ch + 'px !important;break-inside:avoid;}\n' +
      // 絵だけのページ：章の箱を1段ぶんの大きさにし、絵はそこから余白の分だけはみ出させて画面全体に置く
      '#gh-root>section.gh-sec.gh-fullimg{position:relative !important;' + (vertical ? 'width:' + cw : 'height:' + ch) + 'px !important;}\n' +
      // 絵を包む箱の余白や位置指定は外す（電書協の画像ページなど）
      '#gh-root>section.gh-fullimg *:not(img):not(svg):not(image){position:static !important;transform:none !important;margin:0 !important;padding:0 !important;}\n' +
      // 絵は画面と同じ大きさにし、ふだん置かれる位置から余白の分だけずらす。
      // （段組みの中の absolute は2章目以降で1ページずれるため、relative でずらす）
      // 縦書きは絵の右端が右余白の内側に来るので右へ、横書きは左余白の内側に来るので左へずらす
      '#gh-root>section.gh-fullimg img,#gh-root>section.gh-fullimg svg{display:block !important;position:relative !important;' +
      'left:' + (vertical ? ms : -ms) + 'px !important;top:' + (-mt) + 'px !important;' +
      'width:' + PW + 'px !important;height:' + H + 'px !important;max-width:none !important;max-height:none !important;margin:0 !important;' +
      'object-fit:contain !important;}\n' +
      '#gh-root,#gh-root *{orphans:1 !important;widows:1 !important;}\n' +
      '#gh-root img.gh-ink,#gh-note img.gh-ink{filter:url(#gh-ink) !important;}\n' +
      // 文字はメニューを出しているときだけ選べる（アプリが html に gh-selectable を付ける）
      // 文字はいつでも選べる指定にしておき、メニューを出していないときは selectstart で選び始めを止める。
      // 選べる・選べないを CSS で切り替えると、本の全要素のスタイルを計算し直して1秒ほど止まり、
      // メニューを閉じた直後に指でめくると、切り替え前のページが一瞬見えていた
      '#gh-root{-webkit-user-select:text !important;user-select:text !important;-webkit-touch-callout:none !important;}\n' +
      '#gh-root rt,#gh-root rp{-webkit-user-select:none !important;user-select:none !important;}\n' +
      '#gh-root ::selection{background:rgba(70,140,255,.35);}\n' +
      // マーカー（塗り）・下線・検索結果の色
      '::highlight(gh-m-yellow){background-color:rgba(255,214,0,.42);}\n' +
      '::highlight(gh-m-pink){background-color:rgba(255,105,150,.34);}\n' +
      '::highlight(gh-m-blue){background-color:rgba(80,160,255,.32);}\n' +
      '::highlight(gh-m-green){background-color:rgba(90,200,110,.34);}\n' +
      '::highlight(gh-u-yellow){text-decoration:underline 2px #d9a400;text-decoration-skip-ink:none;}\n' +
      '::highlight(gh-u-pink){text-decoration:underline 2px #e0457b;text-decoration-skip-ink:none;}\n' +
      '::highlight(gh-u-blue){text-decoration:underline 2px #2f7fe0;text-decoration-skip-ink:none;}\n' +
      '::highlight(gh-u-green){text-decoration:underline 2px #2e9e4f;text-decoration-skip-ink:none;}\n' +
      '::highlight(gh-search){background-color:rgba(255,150,0,.28);}\n' +
      '::highlight(gh-search-cur){background-color:rgba(255,120,0,.62);}\n' +
      '#gh-root a,#gh-root a:link,#gh-root a:visited{color:inherit !important;text-decoration:none !important;}\n' +
      // 左上の「ページ番号 ｜ 書名」。右端はしおりの印（右から20〜34px）にかからない所まで使い、
      // 書名が入りきらないときだけ「…」で切る
      // 見開きでは、左のページは左上に「ページ番号 ｜ 書名」、右のページは右上にページ番号だけを出す
      // （#gh-header は見開きの最初のページ、#gh-header2 は次のページ）
      '.gh-hd{position:fixed;top:' + (S.insetTop + 3) + 'px;left:8px;right:44px;writing-mode:horizontal-tb !important;-webkit-writing-mode:horizontal-tb !important;' +
      'font:12px/1.4 sans-serif;color:' + base.fg + ';white-space:nowrap;overflow:hidden;text-overflow:ellipsis;' +
      'z-index:10;pointer-events:none;}\n' +
      // 本の CSS（body の text-align:center など）が見出しに効いて位置がずれないよう、文字の並びを固定する
      '.gh-hd,.gh-hd *{text-align:left !important;text-indent:0 !important;letter-spacing:normal !important;' +
      'margin-top:0 !important;margin-bottom:0 !important;padding:0 !important;}\n' +
      // ページ番号は濃く太め、書名は薄く。間に細い縦線を入れて、書名が数字で始まっても番号と混ざらないようにする
      '.gh-hd .gh-pn{font-weight:600;opacity:.8;}\n' +
      '.gh-hd .gh-sep{opacity:.3;margin:0 6px;}\n' +
      '.gh-hd .gh-ttl{opacity:.55;}\n' +
      (spread ? (function () {
        // 左のページは真ん中の手前まで。右のページの番号は、左の番号と同じだけ端から離す
        var l = vertical ? '#gh-header2' : '#gh-header', r = vertical ? '#gh-header' : '#gh-header2';
        return l + '{right:' + (PW + 8) + 'px;}\n' +
          r + '{left:' + (PW + 8) + 'px;right:8px;text-align:right !important;}\n' +
          r + ' .gh-sep,' + r + ' .gh-ttl{display:none;}\n' +
          '#gh-foot{right:' + (PW + 8) + 'px !important;}\n';
      })() : '') +
      // 左下の「章の残り 8ページ」。上の書名と同じ小さな文字で、下の余白の中に、上の書名と同じだけ端から離して置く
      '#gh-foot{position:fixed;bottom:' + (S.insetTop + 3) + 'px;left:8px;right:44px;writing-mode:horizontal-tb !important;-webkit-writing-mode:horizontal-tb !important;' +
      'font:12px/1.4 sans-serif;color:' + base.fg + ';opacity:.55;white-space:nowrap;overflow:hidden;text-align:left !important;text-indent:0 !important;' +
      'letter-spacing:normal !important;margin:0 !important;padding:0 !important;z-index:10;pointer-events:none;display:none;}\n' +
      // しおりの印。見開きでは右上のページ番号にかからないよう、その左に出す
      '#gh-mark{position:fixed;top:' + S.insetTop + 'px;right:' + (spread ? 44 : 20) + 'px;box-sizing:content-box;width:0;height:20px;z-index:10;pointer-events:none;' +
      // 下の端の切れ込みは、透明な下の枠線で作る。印はいつも置いておき、出すときだけ色を付ける。
      // 出し入れ（display）にすると、指で引いて戻るとき、画面の外にあるあいだに出した印が描かれないことがあった
      'border:solid transparent;border-width:0 7px 6px;}\n' +
      '#gh-mark.gh-on{border-left-color:#d64541;border-right-color:#d64541;}\n' +
      // 注の欄。本文と同じ紙の色と文字で下から出す。縦書きの本でも横書きで組む（下から出す横長の欄に収まりやすいため）
      '#gh-note{position:fixed;left:0;right:0;bottom:0;z-index:20;box-sizing:border-box;display:flex;flex-direction:column;max-height:46%;' +
      'padding:18px 20px 0;background:' + base.bg + ';color:' + base.fg + ';box-shadow:0 -6px 20px rgba(0,0,0,.14);' +
      'writing-mode:horizontal-tb !important;-webkit-writing-mode:horizontal-tb !important;text-align:left;font-size:.92rem;line-height:1.75;' +
      '-webkit-user-select:none;user-select:none;transform:translateY(100%);transition:transform 220ms cubic-bezier(.23,1,.32,1);}\n' +
      '#gh-note.gh-open{transform:none;}\n' +
      '#gh-note.gh-closing{transform:translateY(100%);transition-duration:160ms;}\n' +
      // 上の縁の細い線（文字の色を薄くしたもの）
      '#gh-note::before{content:"";position:absolute;left:0;right:0;top:0;height:1px;background:currentColor;opacity:.2;}\n' +
      '#gh-note .gh-note-body{flex:1 1 auto;min-height:0;overflow-y:auto;}\n' +
      // 本の CSS が注の文に効いて、縦に組まれたり、ずれた位置に置かれたりしないようにする
      '#gh-note .gh-note-body *{writing-mode:horizontal-tb !important;-webkit-writing-mode:horizontal-tb !important;position:static !important;' +
      'float:none !important;max-width:100% !important;height:auto !important;max-height:none !important;}\n' +
      '#gh-note .gh-note-body li{list-style:none !important;}\n' +
      '#gh-note a,#gh-note a:link,#gh-note a:visited{color:inherit !important;text-decoration:none !important;}\n' +
      '#gh-note .gh-note-body>*>:first-child{margin-top:0 !important;}\n' +
      '#gh-note .gh-note-go{align-self:flex-end;padding:10px 2px 20px 16px;font:13px/1.4 sans-serif;opacity:.6;}\n';
    // 中身が同じなら書き換えない（書き換えるだけで組み立て直しになる）
    if ($('gh-override').textContent !== css) $('gh-override').textContent = css;
    inkFilter(base.fg);
    tint(base.dark);
  }

  /** 紙と字の色だけが違う設定か。そうなら組み直さなくてよい */
  function onlyColors(a, b) {
    var rest = function (s) { return JSON.stringify(Object.assign({}, s, { bg: 0, fg: 0 })); };
    return rest(a) === rest(b);
  }

  function stylesheetsLoaded() {
    var links = document.querySelectorAll('link[rel=stylesheet]');
    return Promise.all(Array.prototype.map.call(links, function (l) {
      if (l.sheet) return null;
      return new Promise(function (res) { l.addEventListener('load', res); l.addEventListener('error', res); });
    }));
  }

  function waitResources() {
    var ps = [];
    var links = document.querySelectorAll('link[rel=stylesheet]');
    for (var i = 0; i < links.length; i++) {
      (function (l) {
        if (!l.sheet) ps.push(new Promise(function (res) { l.addEventListener('load', res); l.addEventListener('error', res); }));
      })(links[i]);
    }
    // 大きさが分かっている挿絵は待たない
    var imgs = document.querySelectorAll('#gh-root img:not([data-gh-sized])');
    for (var j = 0; j < imgs.length; j++) {
      (function (im) {
        if (!im.complete) ps.push(new Promise(function (res) { im.addEventListener('load', res); im.addEventListener('error', res); }));
      })(imgs[j]);
    }
    var others = Promise.all(ps.slice()).then(function () { mark('css+images'); });
    ps.push(others);
    ps.push(document.fonts.load('16px "gh-main"', 'あ').catch(function () {}).then(function () { mark('font'); }));
    var all = Promise.all(ps).then(function () { return document.fonts.ready; });
    return Promise.race([all, new Promise(function (res) { setTimeout(res, 6000); })]);
  }

  function frames(n) {
    return new Promise(function (res) {
      (function f(k) { if (k <= 0) res(); else requestAnimationFrame(function () { f(k - 1); }); })(n);
    });
  }

  // ---------------------------------------------------------------- ページの計算

  function clampPage(p) { return Math.max(0, Math.min(total - 1, p)); }
  // 画面の点が、本の何ページ目か（見開きの縦書きは、右端から左へ数える）
  function rawPageOfPoint(x, y) {
    if (!vertical) return Math.floor((x + page * PW) / PW);
    if (spread) return Math.floor((W - x + page * PW) / PW);
    return Math.floor((y + page * H) / H);
  }
  function pageOfPoint(x, y) { return clampPage(rawPageOfPoint(x, y)); }
  // 今のページを出すための本文のずらし方（下線の層も同じだけずらす）
  function shiftOf(p) {
    if (!vertical) return { x: -p * PW, y: 0 };
    if (spread) return { x: p * PW, y: 0 };
    return { x: 0, y: -p * H };
  }
  function pageOfRect(r) { return pageOfPoint(r.left + r.width / 2, r.top + r.height / 2); }
  function pageOfEdge(r) { return pageOfPoint(r.left + 1, r.top + 1); }

  function charRect(n, i) {
    range.setStart(n, i);
    range.setEnd(n, i + 1);
    var rs = range.getClientRects();
    for (var k = 0; k < rs.length; k++) if (rs[k].width > 0 || rs[k].height > 0) return rs[k];
    return null;
  }
  function pageAt(n, i) {
    for (var j = i; j < n.data.length && j < i + 64; j++) {
      var r = charRect(n, j);
      if (r) return pageOfRect(r);
    }
    return null;
  }
  function pageAtEnd(n) {
    for (var j = n.data.length - 1; j >= 0 && j > n.data.length - 64; j--) {
      var r = charRect(n, j);
      if (r) return pageOfRect(r);
    }
    return null;
  }
  function pageOfElement(el) {
    var rs = el.getClientRects();
    if (!rs.length) {
      var sec = el.closest ? el.closest('section.gh-sec') : null;
      if (sec && sec !== el) return pageOfElement(sec);
      return pageOfEdge(el.getBoundingClientRect());
    }
    return pageOfEdge(rs[0]);
  }

  function computeTotal() {
    var r = $('gh-end').getBoundingClientRect();
    var pos, size;
    if (!vertical) { pos = r.left + page * PW; size = PW; }
    else if (spread) { pos = W - r.right + page * PW; size = PW; }
    else { pos = r.top + page * H; size = H; }
    total = Math.max(1, Math.floor((pos - 0.5) / size) + 1);
  }

  function computeSecStarts() {
    secStarts = [];
    imagePages = new Set();
    var secs = document.querySelectorAll('#gh-root > section.gh-sec');
    for (var k = 0; k < secs.length; k++) {
      var sp = +secs[k].getAttribute('data-spine');
      var rs = secs[k].getClientRects();
      secStarts[sp] = pageOfEdge(rs.length ? rs[0] : secs[k].getBoundingClientRect());
      if (secs[k].classList.contains('gh-fullimg')) imagePages.add(secStarts[sp]);
    }
  }

  // 絵がどのページにあるか（組み立てのたびに作り直す）。nth は、章の中で何番目の絵か（0 から）
  var imagePagesList = [];
  function computeImagePages() {
    imagePagesList = [];
    var secs = document.querySelectorAll('#gh-root > section.gh-sec');
    for (var s = 0; s < secs.length; s++) {
      var imgs = secs[s].querySelectorAll('img,svg');
      for (var k = 0; k < imgs.length; k++) {
        if (!imgs[k].getClientRects().length) continue;
        imagePagesList.push({ img: imgs[k], page: pageOfElement(imgs[k]), spine: +secs[s].getAttribute('data-spine'), nth: k });
      }
    }
  }

  // 今のページと前後1ページにある絵を、先にデコードしておく。
  // めくり始めたときに絵の用意が間に合わず、一瞬白く見える（ちらつく）のを防ぐ
  function warmImages(p) {
    for (var k = 0; k < imagePagesList.length; k++) {
      var e = imagePagesList[k];
      if (e.page >= p - (spread ? 2 : 1) && e.page <= p + (spread ? 3 : 1) && e.img.decode) e.img.decode().catch(function () {});
    }
  }

  function sectionOfPage(p) {
    var s = -1;
    for (var k = 0; k < secStarts.length; k++) if (secStarts[k] != null && secStarts[k] <= p) s = k;
    return s;
  }

  // loc 以前で一番近い本文の位置（textNodes の番号）
  function findEntry(loc) {
    var lo = 0, hi = textNodes.length - 1, k = -1;
    while (lo <= hi) {
      var mid = (lo + hi) >> 1, e = textNodes[mid];
      if (e.spine < loc.spine || (e.spine === loc.spine && e.start <= loc.offset)) { k = mid; lo = mid + 1; } else hi = mid - 1;
    }
    return k;
  }

  // 位置が絵を指しているとき（offset が -2 以下）の、その絵。絵の位置は offset = -(2 + 章の中で何番目の絵か) で表す
  function imageOfLocation(loc) {
    if (loc.offset > -2) return null;
    return imagePagesList.find(function (e) { return e.spine === loc.spine && e.nth === -2 - loc.offset; }) || null;
  }

  // そのページの最初の文字の位置
  function locationOfPage(p) {
    var N = textNodes.length, res = null;
    if (N) {
      var lo = 0, hi = N;
      while (lo < hi) {
        var mid = (lo + hi) >> 1;
        var sp = pageAt(textNodes[mid].n, 0);
        if (sp === null || sp < p) lo = mid + 1; else hi = mid;
      }
      if (lo > 0) {
        var prev = textNodes[lo - 1], lp = pageAtEnd(prev.n);
        if (lp !== null && lp >= p) {
          var a = 0, b = prev.n.data.length - 1;
          while (a < b) {
            var m = (a + b) >> 1, pg = pageAt(prev.n, m);
            if (pg === null || pg < p) a = m + 1; else b = m;
          }
          res = { spine: prev.spine, offset: prev.start + a, page: pageAt(prev.n, a) };
        }
      }
      if (!res) {
        if (lo >= N) {
          var last = textNodes[N - 1];
          res = { spine: last.spine, offset: last.start + last.n.data.length - 1, page: pageAtEnd(last.n) };
        } else {
          res = { spine: textNodes[lo].spine, offset: textNodes[lo].start, page: pageAt(textNodes[lo].n, 0) };
        }
      }
    }
    // 表紙や挿絵だけのページは「章の先頭」として覚える
    var s = sectionOfPage(p);
    if (s >= 0 && secStarts[s] === p && (!res || res.page === null || res.page > p || res.spine !== s)) return { spine: s, offset: -1 };
    // 文字がなく絵だけのページ（見開き）は、その絵の位置として覚える。次の文字の位置にすると、あとのページを指してしまう
    var im = imagePagesList.find(function (e) { return e.page >= p; });
    if (im && (!res || res.page === null || res.page < p || im.page < res.page)) {
      return { spine: im.spine, offset: im.img.closest('.gh-fullimg') ? -1 : -2 - im.nth };
    }
    return res ? { spine: res.spine, offset: res.offset } : { spine: 0, offset: -1 };
  }

  function pageOfLocation(loc) {
    if (!loc) return 0;
    var secStart = secStarts[loc.spine] != null ? secStarts[loc.spine] : 0;
    if (loc.offset < 0) {
      var im = imageOfLocation(loc);
      return im ? im.page : secStart;
    }
    var k = findEntry(loc), e = textNodes[k];
    if (!e || e.spine !== loc.spine) return secStart;
    var i = Math.max(0, Math.min(loc.offset - e.start, e.n.data.length - 1));
    var pg = pageAt(e.n, i);
    return pg === null ? secStart : pg;
  }

  // ---------------------------------------------------------------- 文字の位置と範囲（文字選択・マーク・検索）

  // DOM の位置（ノード＋何文字目）を、「章＋何文字目」に直す。isEnd のときは範囲の終わりとして扱う
  function pointToLoc(container, offset, isEnd) {
    var k = nodeIndex.get(container);
    if (k !== undefined) {
      var e = textNodes[k];
      return { spine: e.spine, offset: e.start + Math.max(0, Math.min(offset, e.n.data.length)) };
    }
    // ルビの読みや段落の境目などに当たったときは、その位置の次にある本文の文字を探す
    var r = document.createRange();
    try { r.setStart(container, offset); } catch (err) { return null; }
    var lo = 0, hi = textNodes.length;
    while (lo < hi) {
      var mid = (lo + hi) >> 1;
      if (r.comparePoint(textNodes[mid].n, 0) < 0) lo = mid + 1; else hi = mid;
    }
    if (isEnd) {
      var p = textNodes[lo - 1];
      return p ? { spine: p.spine, offset: p.start + p.n.data.length } : null;
    }
    var q = textNodes[lo];
    return q ? { spine: q.spine, offset: q.start } : null;
  }

  // 「章＋何文字目」の範囲を DOM の Range に直す
  function rangeOfLocs(a, b) {
    var ka = findEntry(a), kb = findEntry({ spine: b.spine, offset: b.offset - 1 });
    var ea = textNodes[ka], eb = textNodes[kb];
    if (!ea || !eb || ea.spine !== a.spine || eb.spine !== b.spine) return null;
    var r = document.createRange();
    try {
      r.setStart(ea.n, Math.max(0, Math.min(a.offset - ea.start, ea.n.data.length)));
      r.setEnd(eb.n, Math.max(0, Math.min(b.offset - eb.start, eb.n.data.length)));
    } catch (err) { return null; }
    return r.collapsed ? null : r;
  }

  function locLess(a, b) { return a.spine < b.spine || (a.spine === b.spine && a.offset < b.offset); }

  // 選んでいる文字の範囲と、その文字（ルビの読みは除く）
  function selectionInfo() {
    var sel = window.getSelection();
    if (!sel || sel.isCollapsed || !sel.rangeCount) return null;
    var r = sel.getRangeAt(0);
    var a = pointToLoc(r.startContainer, r.startOffset, false);
    var b = pointToLoc(r.endContainer, r.endOffset, true);
    if (!a || !b || !locLess(a, b)) return null;
    var box = document.createElement('div');
    box.appendChild(r.cloneContents());
    return { start: a, end: b, text: cleanText(box) };
  }

  // マーカー・下線と検索の色付け。本文の DOM を変えずに上から塗るので、組み直しにならない
  var textMarks = [], searchHits = [], searchCur = -1;
  var HL = typeof CSS !== 'undefined' && CSS.highlights && typeof Highlight !== 'undefined';
  function paintHighlights() {
    if (!HL) return;
    CSS.highlights.clear();
    var groups = {};
    textMarks.forEach(function (m) {
      if (m.style === 'underline') return; // 下線は drawUnderlines で別に描く
      var r = rangeOfLocs(m.start, m.end);
      if (!r) return;
      var key = 'gh-m-' + m.color;
      (groups[key] = groups[key] || []).push(r);
    });
    searchHits.forEach(function (h, i) {
      var r = rangeOfLocs({ spine: h.spine, offset: h.offset }, { spine: h.spine, offset: h.offset + h.len });
      if (!r) return;
      var key = i === searchCur ? 'gh-search-cur' : 'gh-search';
      (groups[key] = groups[key] || []).push(r);
    });
    Object.keys(groups).forEach(function (k) {
      var h = new Highlight();
      groups[k].forEach(function (r) { h.add(r); });
      CSS.highlights.set(k, h);
    });
    drawUnderlines();
  }

  // 下線を描く。この WebView は ::highlight の下線（text-decoration）を描かないので、
  // 文字の横に細い線の箱を置く。箱は本文とは別の層（#gh-ul）に置き、本文と同じだけずらして一緒に動かす。
  // 本文の外の層なので、線を足しても本全体の組み直しにはならない
  var UL_COLORS = { yellow: '#d9a400', pink: '#e0457b', blue: '#2f7fe0', green: '#2e9e4f' };
  function underlineLayer() {
    var el = $('gh-ul');
    if (!el) {
      el = document.createElement('div');
      el.id = 'gh-ul';
      el.style.cssText = 'position:absolute;left:0;top:0;width:0;height:0;overflow:visible;pointer-events:none;z-index:5;';
      document.body.appendChild(el);
    }
    return el;
  }
  function drawUnderlines() {
    var layer = underlineLayer(), frag = document.createDocumentFragment();
    var sh = shiftOf(page), ox = -sh.x, oy = -sh.y;
    textMarks.forEach(function (m) {
      if (m.style !== 'underline') return;
      var r = rangeOfLocs(m.start, m.end);
      if (!r) return;
      var rs = r.getClientRects(), color = UL_COLORS[m.color] || UL_COLORS.yellow;
      for (var i = 0; i < rs.length; i++) {
        var b = rs[i];
        if (b.width < 1 || b.height < 1) continue;
        var d = document.createElement('div');
        // 縦書きは文字の右側（傍線）、横書きは文字の下に引く
        var x = vertical ? b.right : b.left, y = vertical ? b.top : b.bottom;
        d.style.cssText = 'position:absolute;background:' + color + ';' +
          'left:' + (x + ox) + 'px;top:' + (y + oy) + 'px;' +
          (vertical ? 'width:2px;height:' + b.height + 'px;' : 'height:2px;width:' + b.width + 'px;');
        frag.appendChild(d);
      }
    });
    layer.replaceChildren(frag);
    layer.style.transform = $('gh-root').style.transform;
  }

  // 画面上の点にあるマークの id
  function markAtPoint(x, y) {
    if (!textMarks.length || !document.caretRangeFromPoint) return null;
    var c = document.caretRangeFromPoint(x, y);
    if (!c) return null;
    var loc = pointToLoc(c.startContainer, c.startOffset, false);
    if (!loc) return null;
    for (var i = textMarks.length - 1; i >= 0; i--) {
      var m = textMarks[i];
      if (!locLess(loc, m.start) && locLess(loc, m.end)) return m.id;
    }
    return null;
  }

  // 本の中を検索する（大文字・小文字は区別しない）
  function searchBook(q, max) {
    q = String(q || '').toLowerCase();
    var out = [];
    if (!q) return out;
    var k = 0;
    while (k < textNodes.length && out.length < max) {
      var spine = textNodes[k].spine, j = k, text = '';
      while (j < textNodes.length && textNodes[j].spine === spine) { text += textNodes[j].n.data; j++; }
      var low = text.toLowerCase(), from = 0, at;
      while (out.length < max && (at = low.indexOf(q, from)) >= 0) {
        var loc = { spine: spine, offset: at };
        out.push({
          spine: spine, offset: at, len: q.length,
          before: text.slice(Math.max(0, at - 24), at).replace(/\s+/g, ' '),
          match: text.substr(at, q.length),
          after: text.slice(at + q.length, at + q.length + 24).replace(/\s+/g, ' '),
          page: pageOfLocation(loc)
        });
        from = at + Math.max(1, q.length);
      }
      k = j;
    }
    return out;
  }

  function textFrom(loc, n) {
    if (!loc || !textNodes.length) return '';
    var k, i = 0;
    if (loc.offset >= 0) {
      k = Math.max(0, findEntry(loc));
      if (textNodes[k].spine === loc.spine) i = Math.max(0, loc.offset - textNodes[k].start);
    } else {
      var im = imageOfLocation(loc);
      k = textNodes.findIndex(function (e) {
        return e.spine >= loc.spine && (!im || (im.img.compareDocumentPosition(e.n) & Node.DOCUMENT_POSITION_FOLLOWING));
      });
      if (k < 0) return '';
    }
    var out = '', e = textNodes[k];
    while (e && out.length < n * 2) { out += e.n.data.slice(i); i = 0; e = textNodes[++k]; }
    return out.replace(/\s+/g, ' ').trim().slice(0, n);
  }

  // ---------------------------------------------------------------- 移動

  function goTo(p, notify) {
    closeNote();
    p = clampPage(Math.round(p) || 0);
    // 見開きでは、見開きの最初のページ（偶数）から出す
    if (spread) p -= p % 2;
    page = p;
    var sh = shiftOf(p);
    $('gh-root').style.transform = 'translate(' + sh.x + 'px,' + sh.y + 'px)';
    var ul = $('gh-ul');
    if (ul) ul.style.transform = $('gh-root').style.transform;
    updateChrome();
    warmImages(page);
    if (notify !== false) {
      curLoc = locationOfPage(page);
      post('page', { page: page, total: total, loc: curLoc, spread: spread });
    }
    return page;
  }

  // 上の「ページ番号 ｜ 書名」を1つ書く。絵だけのページ・空白のページ・本の終わりのあとでは出さない
  function fillHeader(h, p) {
    if (!h.firstChild) {
      h.classList.add('gh-hd');
      ['gh-pn', 'gh-sep', 'gh-ttl'].forEach(function (c) { var s = document.createElement('span'); s.className = c; h.appendChild(s); });
      h.children[1].textContent = '｜';
    }
    h.children[0].textContent = String(p + 1);
    h.children[2].textContent = cfg.title || '';
    h.style.display = S.showHeader && p < total && !imagePages.has(p) && !blankPages.has(p) ? 'block' : 'none';
  }

  function updateChrome() {
    fillHeader($('gh-header'), page);
    var h2 = $('gh-header2');
    if (spread) {
      if (!h2) {
        h2 = document.createElement('div');
        h2.id = 'gh-header2';
        $('gh-header').parentNode.insertBefore(h2, $('gh-header').nextSibling);
      }
      fillHeader(h2, page + 1);
    } else if (h2) h2.style.display = 'none';
    // 見開きでは、章の残りは見開きのあとのページで数える（あとのページが空白か本の終わりのあとなら、前のページで）
    var last = spread && page + 1 < total && !blankPages.has(page + 1) ? page + 1 : page;
    // 章の残りページ：次の目次の項目が始まるページ（なければ本の終わり）まで、このページのあとに何ページあるか。
    // 絵だけのページ、目次のない本、最初の項目より前のページでは出さない
    var foot = $('gh-foot'), left = '';
    if (S.showChapterLeft && !imagePages.has(last) && !blankPages.has(last) && chapterStarts.length && last >= chapterStarts[0]) {
      var next = total;
      for (var ci = 0; ci < chapterStarts.length; ci++) if (chapterStarts[ci] > last) { next = chapterStarts[ci]; break; }
      var rest = 0;
      for (var q = last + 1; q < next; q++) if (!blankPages.has(q)) rest++; // 見開きの空白のページは数えない
      left = rest > 0 ? '章の残り ' + rest + 'ページ' : '章の最後のページ';
    }
    if (foot.textContent !== left) foot.textContent = left;
    foot.style.display = left ? 'block' : 'none';
    $('gh-mark').classList.toggle('gh-on', marks.has(page) || (spread && marks.has(page + 1)));
  }

  /**
   * 外字の画像を、文字の色のインクとして描くフィルター。
   * 外字は白い背景を塗った画像が多く、色のある紙（セピア・E ink など）の上では白い四角が浮く。
   * 明るいところほど透明にし、残った部分を文字の色で塗るので、紙の色になじみ、反転でも明るい字になる。
   * もともと透明な部分は透明のまま（透明度から明るさを引く）
   */
  function inkFilter(fg) {
    var m = $('gh-ink-m');
    if (!m) {
      var ns = 'http://www.w3.org/2000/svg';
      var svg = document.createElementNS(ns, 'svg');
      svg.setAttribute('width', '0');
      svg.setAttribute('height', '0');
      svg.setAttribute('aria-hidden', 'true');
      svg.style.position = 'absolute';
      var f = document.createElementNS(ns, 'filter');
      f.setAttribute('id', 'gh-ink');
      f.setAttribute('color-interpolation-filters', 'sRGB');
      m = document.createElementNS(ns, 'feColorMatrix');
      m.setAttribute('id', 'gh-ink-m');
      m.setAttribute('type', 'matrix');
      f.appendChild(m);
      svg.appendChild(f);
      document.body.appendChild(svg);
    }
    var c = [1, 3, 5].map(function (i) { return (parseInt(fg.substr(i, 2), 16) / 255).toFixed(4); });
    var v = '0 0 0 0 ' + c[0] + ' 0 0 0 0 ' + c[1] + ' 0 0 0 0 ' + c[2] + ' -0.2126 -0.7152 -0.0722 1 0';
    if (m.getAttribute('values') !== v) m.setAttribute('values', v);
  }

  /** 目印のない外字：本文の中の、文字と同じくらい（1.5文字分まで）の小さな画像も、インクとして描く */
  function markInk() {
    var imgs = document.querySelectorAll('#gh-root img:not(.gh-ink)');
    for (var k = 0; k < imgs.length; k++) {
      var img = imgs[k];
      if (img.closest('.gh-fullimg')) continue;
      var r = img.getBoundingClientRect();
      var fs = parseFloat(getComputedStyle(img).fontSize) || 18;
      if (r.width > 0 && r.height > 0 && r.width <= fs * 1.5 && r.height <= fs * 1.5) img.classList.add('gh-ink');
    }
  }

  /**
   * 見開きにするか。横向きで、1ページが 500px 以上取れる広い画面（タブレットの横向きなど）だけ。
   * 縦書きは段組みの折り返し（column-wrap）が使える WebView だけ（使えなければ1ページのまま）
   */
  function useSpread() {
    if (S.spread === false || W <= H || W / 2 < 500) return false;
    if (vertical && !(window.CSS && CSS.supports && CSS.supports('column-wrap', 'wrap'))) return false;
    return true;
  }

  /**
   * 章の始まりを見開きの最初のページ（偶数のページ）にそろえる。奇数のページから始まる章の前に、空白のページを1つ入れる。
   * 空白のページを入れると、そのあとのページはちょうど1つずつずれるので、1回測るだけで全部の章を決められる
   */
  function alignChapters() {
    var secs = document.querySelectorAll('#gh-root > section.gh-sec'), add = [], shift = 0;
    for (var k = 1; k < secs.length; k++) {
      var st = secStarts[+secs[k].getAttribute('data-spine')];
      if (st == null) continue;
      if ((st + shift) % 2 === 1) { add.push(secs[k]); shift++; }
    }
    add.forEach(function (sec) {
      var b = document.createElement('div');
      b.className = 'gh-blank';
      sec.parentNode.insertBefore(b, sec);
    });
    return add.length > 0;
  }

  // 空白のページが何ページ目か。総ページ数を数え直したあとに測る（前の総ページ数のままだと、最後のほうのページが切り詰められる）
  function measureBlanks() {
    blankPages = new Set();
    document.querySelectorAll('#gh-root > div.gh-blank').forEach(function (b) {
      var rs = b.getClientRects();
      blankPages.add(pageOfEdge(rs.length ? rs[0] : b.getBoundingClientRect()));
    });
  }

  // 今のページ（見開きでは2ページ）に見えているか
  function onScreen(p) { return p === page || (spread && p === page + 1); }

  function updateMarkPages() {
    markPages = markLocs.map(pageOfLocation);
    marks = new Set(markPages);
  }

  /** 向きを変えて組み直しているあいだ、前の組み方のままの本文を見せないよう、紙の色で覆う */
  function cover(on) {
    var c = $('gh-cover');
    if (!on) { if (c) c.remove(); return; }
    if (c) return;
    c = document.createElement('div');
    c.id = 'gh-cover';
    c.style.cssText = 'position:fixed;left:0;top:0;right:0;bottom:0;z-index:30;margin:0;background:' + paperInk().bg + ';';
    document.body.appendChild(c);
  }

  async function layout(loc) {
    var seq = ++layoutSeq;
    // 画面の大きさ（向き）が変わったら、見えていたしおりを覚えておき、組み直したあとの画面にも入れる
    if (ready && W && total && (window.innerWidth !== W || window.innerHeight !== H)) {
      // （もう大きさが変わっていて今は測れないので、前に調べたページで見る）
      if (!keepLocs) keepLocs = markLocs.filter(function (l, i) { return onScreen(markPages[i]); });
      cover(true);
    }
    W = window.innerWidth;
    H = window.innerHeight;
    spread = useSpread();
    PW = spread ? Math.floor(W / 2) : W;
    // 前の組み立てで入れた空白のページは、いったん外す（ページの割り方が変わるため）
    document.querySelectorAll('#gh-root > div.gh-blank').forEach(function (b) { b.remove(); });
    blankPages = new Set();
    applyCss();
    await waitResources();
    mark('resources');
    await frames(2);
    mark('layout-frames');
    if (seq !== layoutSeq) return;
    markInk();
    // ページの割り方が変わるので、目次のページを調べ直すまでは章の残りを出さない
    chapterStarts = [];
    page = 0;
    $('gh-root').style.transform = 'none';
    total = 1e9;
    computeTotal();
    computeSecStarts();
    if (spread && alignChapters()) {
      computeTotal();
      computeSecStarts();
      measureBlanks();
    }
    computeImagePages();
    mark('paginate');
    updateMarkPages();
    goTo(pageOfLocation(loc), false);
    if (keepLocs && keepLocs.length && !keepLocs.some(function (l) { return onScreen(pageOfLocation(l)); })) {
      loc = keepLocs[0];
      goTo(pageOfLocation(loc), false);
    }
    keepLocs = null;
    cover(false);
    mark('locate');
    curLoc = loc || locationOfPage(page);
    document.documentElement.classList.add('gh-ready');
    // 先に本文を出し、目次の各項目のページはあとから調べて送る（目次を待たずに読み始められるように）
    post('layout', { total: total, page: page, loc: curLoc, spread: spread });
    var toc = await tocPages();
    mark('toc');
    if (seq !== layoutSeq) return;
    chapterStarts = toc.map(function (t) { return t.page; }).filter(function (p, i, a) { return p >= 0 && a.indexOf(p) === i; })
      .sort(function (a, b) { return a - b; });
    updateChrome();
    post('toc', { toc: toc });
  }

  // ---------------------------------------------------------------- 目次

  // 目次のファイルを読むのは1回だけ（読み始めに並行して呼び、ページを割ったあとにも呼ぶ）
  function loadToc() {
    if (!tocRaw) tocRaw = readToc();
    return tocRaw;
  }

  async function readToc() {
    var items = [];
    try {
      if (cfg.nav) {
        var nu = new URL(cfg.nav, cfg.base).href;
        items = parseNav(await fetchText(nu), nu);
      }
      if (!items.length && cfg.ncx) {
        var cu = new URL(cfg.ncx, cfg.base).href;
        items = parseNcx(await fetchText(cu), cu);
      }
    } catch (e) {
      post('log', { msg: 'toc: ' + e });
    }
    return items;
  }

  function parseNav(text, url) {
    var d = parseDoc(text);
    if (!d) return [];
    var navs = Array.prototype.slice.call(d.getElementsByTagName('nav'));
    var nav = navs.find(function (n) {
      var t = n.getAttributeNS(OPS, 'type') || n.getAttribute('epub:type') || '';
      return t.split(/\s+/).indexOf('toc') >= 0;
    }) || navs[0];
    if (!nav) return [];
    var out = [];
    function child(el, name) {
      for (var i = 0; i < el.children.length; i++) if (el.children[i].localName === name) return el.children[i];
      return null;
    }
    function walk(ol, level) {
      for (var i = 0; i < ol.children.length; i++) {
        var li = ol.children[i];
        if (li.localName !== 'li') continue;
        var a = child(li, 'a') || child(li, 'span');
        if (a) {
          var href = a.getAttribute('href');
          out.push({ label: cleanText(a), level: level, href: href ? abs(href, url) : null });
        }
        var sub = child(li, 'ol');
        if (sub) walk(sub, level + 1);
      }
    }
    var ol = child(nav, 'ol') || nav.getElementsByTagName('ol')[0];
    if (ol) walk(ol, 0);
    return out;
  }

  function parseNcx(text, url) {
    if (!text) return [];
    var d = new DOMParser().parseFromString(text, 'application/xml');
    var out = [];
    function walk(parent, level) {
      for (var i = 0; i < parent.children.length; i++) {
        var np = parent.children[i];
        if (np.localName !== 'navPoint') continue;
        var lab = np.getElementsByTagName('text')[0];
        var c = null;
        for (var j = 0; j < np.children.length; j++) if (np.children[j].localName === 'content') c = np.children[j];
        out.push({ label: lab ? lab.textContent.trim() : '', level: level, href: c ? abs(c.getAttribute('src'), url) : null });
        walk(np, level + 1);
      }
    }
    var map = d.getElementsByTagName('navMap')[0];
    if (map) walk(map, 0);
    return out;
  }

  async function tocPages() {
    var items = await loadToc();
    var seenResolved = false;
    return items.map(function (it) {
      var p = -1;
      if (it.href) {
        try {
          var u = new URL(it.href);
          var j = spineMap.get(decode(u.pathname));
          if (j !== undefined) {
            var el = (u.hash ? $('gh' + j + '-' + decode(u.hash.slice(1))) : null) || $('gh-s' + j);
            if (el) p = pageOfElement(el);
          }
        } catch (e) { /* ignore */ }
      }
      if (p < 0) {
        post('log', { msg: 'toc unresolved: ' + it.label + ' ' + it.href });
        // 目次の先頭にある「表紙」などで、行き先が本の中に無いときは最初のページへ
        if (!seenResolved) p = 0;
      } else {
        seenResolved = true;
      }
      return { label: it.label, level: it.level, page: p };
    });
  }

  // ---------------------------------------------------------------- タップとスワイプ

  // 横方向のドラッグ（指に合わせたページめくり）はアプリ側（PageView）が受け持つ。ここではタップだけを扱う

  // メニューを出していないときは、文字の選び始めを止める（長押しで選ばれないようにする）
  var selectableOn = false;
  document.addEventListener('selectstart', function (e) {
    if (!selectableOn) e.preventDefault();
  }, true);

  // 指を置いた時点で文字を選んでいたか。選んでいる最中のタップは、選択を外すだけにする
  var hadSelection = false;
  document.addEventListener('touchstart', function () {
    var sel = window.getSelection();
    hadSelection = !!(sel && !sel.isCollapsed);
  }, { passive: true, capture: true });
  document.addEventListener('selectionchange', function () {
    var sel = window.getSelection();
    post('selection', { active: !!(sel && !sel.isCollapsed) });
  });

  // ---------------------------------------------------------------- 注のポップアップ

  // 注の番号を押したら、注の場所へ移らずに、画面の下に注の文だけを出す。
  // 注かどうかは、注の印（epub:type="noteref" など）、注の側に元へ戻るリンクがあること、番号が小さな上付きの文字であること、のどれかで見分ける
  var NOTE_TYPE = /(^|\s)(footnote|endnote|rearnote|note)(\s|$)/;
  var noteEl = null, noteTarget = null;

  function epubType(e) { return (e.getAttributeNS && e.getAttributeNS(OPS, 'type')) || e.getAttribute('epub:type') || ''; }
  function isSecBox(n) {
    return !n || n.nodeType !== 1 || n.id === 'gh-root' || n.classList.contains('gh-sec') || n.classList.contains('gh-body');
  }

  // 注の文のまとまり。注の印が付いた要素があればそれ、なければ行き先を含むいちばん近い段落などの箱
  function noteBlock(el) {
    for (var m = el; !isSecBox(m); m = m.parentNode) {
      if (NOTE_TYPE.test(epubType(m)) || /(^|\s)doc-(foot|end)note(\s|$)/.test(m.getAttribute('role') || '')) return m;
    }
    for (var n = el; !isSecBox(n); n = n.parentNode) {
      if (/^(aside|li|dd|dt|p|div|blockquote|td|section|footer)$/.test(n.localName)) return n;
    }
    return null;
  }

  // 注の側に、押した番号へ戻るリンクがあるか
  function hasBackLink(a, block) {
    var ids = [];
    for (var n = a, k = 0; n && n.nodeType === 1 && k < 4; n = n.parentNode, k++) if (n.id) ids.push(n.id);
    if (!ids.length) return false;
    var links = block.querySelectorAll('a[data-gh-target]');
    for (var i = 0; i < links.length; i++) if (ids.indexOf(links[i].getAttribute('data-gh-target')) >= 0) return true;
    return block.localName === 'a' && ids.indexOf(block.getAttribute('data-gh-target')) >= 0;
  }

  function isNoteRef(a, el, block) {
    if (/(^|\s)noteref(\s|$)/.test(epubType(a)) || /doc-noteref/.test(a.getAttribute('role') || '')) return true;
    // 章の頭へのリンク（本の中の目次ページなど）は、印がなければ注として扱わない
    if (/^gh-s\d+$/.test(el.id) || !block) return false;
    // 行き先が注の番号のリンクそのもの（注の側から本文へ戻るリンク）は、今までどおりページを移る
    var ref = el.closest('a[data-gh-target]') || (/^(sup|span|small)$/.test(el.localName) ? el.querySelector('a[data-gh-target]') : null);
    if (ref) return false;
    if (NOTE_TYPE.test(epubType(block)) || /doc-(foot|end)note/.test(block.getAttribute('role') || '')) return true;
    if (hasBackLink(a, block)) return true;
    var label = (a.textContent || '').trim();
    return label.length > 0 && label.length <= 6 && !!(a.closest('sup') || a.querySelector('sup'));
  }

  // 注の文を写して、欄に入れる形にする。写しの id は外し、リンクは押しても動かないようにする
  function noteContent(block) {
    var parts = [block];
    if (block.localName === 'dt') {
      for (var s = block.nextElementSibling; s && s.localName === 'dd'; s = s.nextElementSibling) parts.push(s);
    }
    var box = document.createElement('div');
    parts.forEach(function (p) { box.appendChild(p.cloneNode(true)); });
    var withId = box.querySelectorAll('[id]');
    for (var i = 0; i < withId.length; i++) withId[i].removeAttribute('id');
    var links = box.querySelectorAll('a');
    for (var j = 0; j < links.length; j++) { links[j].removeAttribute('data-gh-target'); links[j].removeAttribute('data-gh-ext'); }
    var text = box.textContent.replace(/\s+/g, '');
    // 文が無いもの、長すぎるもの（章の本文をまるごと包んだ箱など）は注として出さない
    if ((!text && !box.querySelector('img,svg')) || text.length > 2000) return null;
    return box;
  }

  function showNote(el, block) {
    var content = noteContent(block);
    if (!content) return false;
    if (noteEl) removeNote(noteEl);
    var n = document.createElement('div');
    n.id = 'gh-note';
    var body = document.createElement('div');
    body.className = 'gh-note-body';
    body.appendChild(content);
    var go = document.createElement('div');
    go.className = 'gh-note-go';
    go.textContent = '注のページへ';
    n.appendChild(body);
    n.appendChild(go);
    document.body.appendChild(n);
    noteEl = n;
    noteTarget = el;
    void n.offsetHeight;
    n.classList.add('gh-open');
    post('note', { open: true });
    return true;
  }

  function removeNote(n) { if (n.parentNode) n.parentNode.removeChild(n); }

  function closeNote() {
    if (!noteEl) return;
    var n = noteEl;
    noteEl = null;
    noteTarget = null;
    n.classList.remove('gh-open');
    n.classList.add('gh-closing');
    setTimeout(function () { removeNote(n); }, 170);
    post('note', { open: false });
  }

  document.addEventListener('click', function (e) {
    e.preventDefault();
    if (!ready) { post('tap', { x: e.clientX / (W || 1), y: e.clientY / (H || 1) }); return; }
    if (hadSelection) {
      hadSelection = false;
      var s0 = window.getSelection();
      if (s0) s0.removeAllRanges();
      return;
    }
    var t = e.target;
    // 注の欄を出しているあいだは、欄の外を押すと閉じるだけ（ページは送らない）。欄の中は「注のページへ」だけが動く
    if (noteEl) {
      if (noteEl.contains(t)) {
        if (t.closest && t.closest('.gh-note-go')) {
          var dest = noteTarget;
          closeNote();
          if (dest) {
            post('jump', { from: page });
            goTo(pageOfElement(dest));
          }
        }
        return;
      }
      closeNote();
      return;
    }
    var a = t.closest ? t.closest('a') : null;
    if (a) {
      var id = a.getAttribute('data-gh-target');
      if (id) {
        var el = $(id);
        if (el) {
          if (isNoteRef(a, el, noteBlock(el)) && showNote(el, noteBlock(el))) return;
          post('jump', { from: page });
          goTo(pageOfElement(el));
        }
        return;
      }
      var ext = a.getAttribute('data-gh-ext');
      if (ext) { post('external', { url: ext }); return; }
    }
    // 挿絵はダブルタップで全画面表示。1回だけのタップはふつうのタップ（ページ送り・メニュー）として扱う
    var src = imageSrcAt(t);
    var tap = { x: e.clientX / W, y: e.clientY / H, mark: markAtPoint(e.clientX, e.clientY) };
    if (src) {
      if (pendingTap && pendingTap.src === src) {
        clearTimeout(pendingTap.timer);
        pendingTap = null;
        // 画面の中の画像の位置と、ダブルタップした所を渡す（その場から拡大するため。どちらも画面の幅・高さに対する割合）
        var im = imageElAt(t);
        var r = im ? im.getBoundingClientRect() : null;
        post('image', {
          src: src,
          x: e.clientX / W, y: e.clientY / H,
          rect: r ? [r.left / W, r.top / H, r.width / W, r.height / H] : null
        });
        return;
      }
      if (pendingTap) { clearTimeout(pendingTap.timer); post('tap', pendingTap.tap); }
      pendingTap = { src: src, tap: tap, timer: setTimeout(function () { var p = pendingTap; pendingTap = null; if (p) post('tap', p.tap); }, 280) };
      return;
    }
    post('tap', tap);
  }, true);

  var pendingTap = null;
  function imageElAt(t) {
    var img = t.closest ? t.closest('img,image') : null;
    if (!img && t.localName === 'svg') img = t.querySelector('image');
    return img || null;
  }

  function imageSrcAt(t) {
    var img = imageElAt(t);
    if (!img) return null;
    var r = img.getBoundingClientRect();
    if (r.width <= 64 || r.height <= 64) return null;
    var src = img.localName === 'img' ? (img.currentSrc || img.src) : (img.getAttributeNS(XLINK, 'href') || img.getAttribute('href'));
    return src && !/^data:/i.test(src) ? src : null;
  }

  var resizeTimer = null;
  window.addEventListener('resize', function () {
    if (!ready || (window.innerWidth === W && window.innerHeight === H)) return;
    clearTimeout(resizeTimer);
    cover(true);
    resizeTimer = setTimeout(function () {
      layout(curLoc).catch(function (e) { cover(false); post('log', { msg: 'resize: ' + e }); });
    }, 150);
  });

  // ---------------------------------------------------------------- アプリから呼ぶ関数

  window.gh = {
    start: function (c) {
      mark('start');
      cfg = c;
      S = c.settings;
      vertical = !!S.vertical;
      document.documentElement.lang = c.lang || 'ja';
      // 本文の読み込みと並行して、表示設定のCSSを入れてフォントの読み込みを始めておく
      W = window.innerWidth;
      H = window.innerHeight;
      applyCss();
      fontReady = document.fonts.load('16px "gh-main"', 'あ').catch(function () {}).then(function () { mark('font-preloaded'); });
      // 目次のファイルも本文と並行して読んでおく
      loadToc();
      build()
        .then(function () { ready = true; return layout(c.location || null); })
        .catch(function (e) { post('error', { msg: String((e && e.stack) || e) }); });
      return true;
    },
    update: function (s) {
      var apply = function () {
        var keep = ready && onlyColors(S, s);
        S = s;
        vertical = !!s.vertical;
        if (keep) applyCss();
        else if (ready) layout(curLoc);
      };
      // フォントを変えたときは、新しいフォントを読み込み終えてから組み直す。
      // 先に組み直すと、仮のフォントで1回、届いてからもう1回と、2回組み立てることになる
      if (S && s.fontUrl !== S.fontUrl && typeof FontFace !== 'undefined') {
        new FontFace('gh-preload', 'url("' + s.fontUrl + '")').load().then(apply, apply);
      } else {
        apply();
      }
      return true;
    },
    setSelectable: function (on) {
      selectableOn = !!on;
      if (!on) { var sel = window.getSelection(); if (sel) sel.removeAllRanges(); }
      return true;
    },
    selection: function () { return selectionInfo(); },
    clearSelection: function () { var sel = window.getSelection(); if (sel) sel.removeAllRanges(); return true; },
    markAt: function (x, y) { return markAtPoint(x, y); },
    setTextMarks: function (list) { textMarks = list || []; paintHighlights(); return true; },
    search: function (q) { return searchBook(q, 500); },
    setSearch: function (hits, cur) { searchHits = hits || []; searchCur = cur; paintHighlights(); return true; },
    goTo: function (p) { return goTo(p); },
    closeNote: function () { closeNote(); return true; },
    snippet: function () {
      var loc = curLoc || locationOfPage(page);
      return { loc: loc, text: textFrom(loc, 80) };
    },
    pagesOf: function (locs) { return locs.map(function (l) { return pageOfLocation(l); }); },
    // しおりの位置を渡す。印を出すページは、ここで調べる
    setMarks: function (locs) {
      markLocs = locs || [];
      updateMarkPages();
      if (ready) updateChrome();
      return true;
    }
  };
})();
