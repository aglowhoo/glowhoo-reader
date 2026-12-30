// パソコン版の読書画面とアプリとの橋（スマホ版の GHNative と evaluateJavascript の代わり）。
// 読書画面は窓の中の iframe（http://gh.localhost/）で開くので、外の画面とは postMessage でやりとりする
(function () {
  var host = '*';
  function send(o) { parent.postMessage(o, host); }

  window.GHNative = {
    post: function (ev, json) {
      // 組み直しやページの移動で字が動いたら、選んだ所とハイライトの塗りも合わせる
      if (ev === 'layout' || ev === 'page') { drawBand(); drawMarks(); }
      send({ gh: 'event', ev: ev, data: json });
    }
  };

  // ---------------------------------------------------------------- ページ送り

  // 前のページと次のページの写しを、ブラウザーの仕組み（View Transitions）で並べて動かす。
  // 長さと緩め方はスマホ版（PageView）と同じ
  var style = document.createElement('style');
  style.textContent = '::view-transition-old(root),::view-transition-new(root){animation:none;mix-blend-mode:normal}';
  document.head.appendChild(style);

  // 本文を別の層に描くと、文字のなめらかさが ClearType ではなく白黒の濃淡になる。
  // ClearType は横方向しかなめらかにせず、縁に色がにじんで、拡大率 100% の画面では字がギザギザに見える
  style.textContent += '#gh-root{will-change:transform}';

  /** p ページへ、中身を dir の向き（1：右へ、-1：左へ）に動かしてめくる。fade なら、動かさずに浮かび上がらせる */
  function turn(p, dir, fade) {
    if (matchMedia('(prefers-reduced-motion: reduce)').matches) { window.gh.goTo(p); return; }
    // 動いている途中で次をめくると、前の動きは終わりまで飛ぶ
    var t = document.startViewTransition(function () { window.gh.goTo(p); });
    t.ready.then(function () {
      if (fade) { move('new', { opacity: [0, 1] }); return; }
      slide('old', 0, dir);
      slide('new', -dir, 0);
    }).catch(function () { /* 飛ばされた */ });
  }

  function slide(which, from, to) {
    move(which, { transform: ['translateX(' + from * 100 + '%)', 'translateX(' + to * 100 + '%)'] });
  }

  function move(which, frames) {
    document.documentElement.animate(
      frames,
      { duration: 240, easing: 'cubic-bezier(.215,.61,.355,1)', fill: 'both', pseudoElement: '::view-transition-' + which + '(root)' }
    );
  }

  // ---------------------------------------------------------------- 外の画面とのやりとり

  window.addEventListener('message', function (m) {
    var c = m.data;
    if (m.source !== parent || !c || c.gh !== 'call') return;
    if (c.fn === 'start') setLook(c.args[0].settings);
    if (c.fn === 'update') setLook(c.args[0]);
    var result = null, error = null;
    try { result = (c.fn === 'turn' ? turn : window.gh[c.fn]).apply(null, c.args || []); } catch (e) { error = String(e); }
    if (c.fn === 'setTextMarks' || c.fn === 'setSearch' || c.fn === 'update') drawMarks();
    send({ gh: 'reply', id: c.id, result: result, error: error });
  });

  // キーとホイールは外の画面で受ける（読書画面が前にあるときも効くように）
  window.addEventListener('keydown', function (e) {
    // ブラウザーとしての操作（読み込み直し・検索・印刷など）は起こさない
    if (/^(Arrow|Page|Home|End| |Escape|F\d)/.test(e.key) || (e.ctrlKey && /^[afgpr]$/i.test(e.key))) e.preventDefault();
    if (e.ctrlKey && /^f$/i.test(e.key)) send({ gh: 'find' });
    if (e.isComposing || e.ctrlKey || e.altKey || e.metaKey) return;
    send({ gh: 'key', key: e.key, repeat: e.repeat });
  });
  window.addEventListener('wheel', function (e) {
    if (!e.ctrlKey) send({ gh: 'wheel', dy: e.deltaY });
  }, { passive: true });

  // マウスの横のボタン（戻る・進む）。ブラウザーとしての「戻る」は起こさず、外の画面で受ける
  ['mousedown', 'mouseup'].forEach(function (name) {
    window.addEventListener(name, function (e) {
      if (e.button < 3) return;
      e.preventDefault();
      if (name === 'mouseup') send({ gh: 'side', back: e.button === 3 });
    }, true);
  });

  // ---------------------------------------------------------------- 文字の選択

  // マウスでは、いつでもドラッグで文字を選べる。文字を選んだあとのクリックが、ページ送りにならないようにする
  function selected() { return !getSelection().isCollapsed; }
  var down = null; // 左のボタンを押した所と、そのとき文字を選んでいたか
  window.addEventListener('mousedown', function (e) {
    if (e.button !== 0) return;
    down = { x: e.clientX, y: e.clientY, had: selected() };
    // 続けてクリックしてめくるときに、語や段落が選ばれないようにする
    if (e.detail > 1) e.preventDefault();
  }, true);
  // 余白に字はないので、ブラウザーに任せると、余白まで引いたときに本の終わりまで選んでしまう。
  // 端が画面の外に出たら、押した所・離した所にいちばん近い、見えている字に直す
  window.addEventListener('mousemove', function (e) {
    if (down && e.buttons & 1) requestAnimationFrame(function () { keepOnPage(e); drawBand(); });
  });
  window.addEventListener('mouseup', function (e) { if (e.button === 0) keepOnPage(e); }, true);
  function keepOnPage(e) {
    var s = getSelection();
    if (!down || s.isCollapsed) return;
    var a = visible(s.anchorNode, s.anchorOffset), b = visible(s.focusNode, s.focusOffset);
    if (a && b) return;
    var from = !a && nearest(down.x, down.y), to = !b && nearest(e.clientX, e.clientY);
    if ((!a && !from) || (!b && !to)) return;
    s.setBaseAndExtent(a ? s.anchorNode : from.startContainer, a ? s.anchorOffset : from.startOffset, b ? s.focusNode : to.startContainer, b ? s.focusOffset : to.startOffset);
  }
  /** その字の前か後ろが、今見えているか */
  function visible(node, at) {
    if (!node || node.nodeType !== 3 || !document.getElementById('gh-root').contains(node)) return false;
    var r = document.createRange();
    r.setStart(node, Math.max(0, at - 1));
    r.setEnd(node, Math.min(node.length, at + 1));
    return Array.prototype.some.call(r.getClientRects(), function (b) {
      return b.width && b.height && b.right > 0 && b.left < innerWidth && b.bottom > 0 && b.top < innerHeight;
    });
  }
  var look = null; // 今の表示設定
  function setLook(settings) {
    look = settings;
    // 暗い紙では明るく、明るい紙では暗く重ねて、字が隠れないようにする
    document.documentElement.style.setProperty('--gh-over', parseInt(look.bg.slice(1, 3), 16) < 128 ? 'screen' : 'multiply');
  }

  // 選んだ文字の塗り。ブラウザーの塗りはルビの前後などで分かれていて、つなぎ目の重なりが濃い線に見えるので、
  // 塗りは透明にして、行ごとに1つにまとめた帯を本文の上に重ねる
  style.textContent += 'html #gh-root ::selection{background:transparent}' +
    '.gh-band{position:fixed;inset:0;z-index:6;pointer-events:none;mix-blend-mode:var(--gh-over)}' +
    '.gh-band.gh-under{z-index:-1;mix-blend-mode:normal}.gh-band div{position:absolute;}';
  var bands = {};
  /** 帯を敷く層。under なら本文の下、そうでなければ上。色の濃さは層ごとに付けるので、中で重なっても濃くならない */
  function paint(name, color, alpha, under, lines) {
    var el = bands[name];
    if (!el) {
      if (!lines.length) return;
      el = bands[name] = document.createElement('div');
      el.className = under ? 'gh-band gh-under' : 'gh-band';
      el.style.opacity = alpha;
      document.body.appendChild(el);
    }
    el.replaceChildren.apply(el, lines.map(function (l) {
      var d = document.createElement('div');
      d.style.cssText = 'background:rgb(' + color + ');left:' + l.left + 'px;top:' + l.top + 'px;width:' + (l.right - l.left) + 'px;height:' + (l.bottom - l.top) + 'px';
      return d;
    }));
  }
  document.addEventListener('selectionchange', drawBand);
  function drawBand() {
    var s = getSelection();
    paint('selection', '70,140,255', 0.35, false, s.isCollapsed ? [] : linesOf(s.getRangeAt(0)));
  }

  // ハイライトと検索の結果の塗りも、同じ理由で帯にする。範囲は reader.js が登録したものを使い、色は reader.js の ::highlight と同じ
  var MARKS = {
    'gh-m-yellow': ['255,214,0', 0.42], 'gh-m-pink': ['255,105,150', 0.34], 'gh-m-blue': ['80,160,255', 0.32], 'gh-m-green': ['90,200,110', 0.34],
    'gh-search': ['255,150,0', 0.28], 'gh-search-cur': ['255,120,0', 0.62]
  };
  Object.keys(MARKS).forEach(function (c) { style.textContent += 'html #gh-root ::highlight(' + c + '){background-color:transparent}'; });
  window.addEventListener('resize', function () { requestAnimationFrame(drawMarks); });
  function drawMarks() {
    Object.keys(MARKS).forEach(function (c) {
      var under = [], over = [];
      (CSS.highlights.get(c) || []).forEach(function (range) {
        var lines = linesOf(range);
        if (!lines.length) return; // 今のページにない
        var to = onOwnPaper(range.startContainer) ? over : under;
        to.push.apply(to, lines);
      });
      paint(c, MARKS[c][0], MARKS[c][1], true, under);
      paint(c + '-over', MARKS[c][0], MARKS[c][1], false, over);
    });
  }
  /** 囲み記事など、自分の背景を持つ所の中か。下に敷くと背景に隠れるので、上に重ねる */
  function onOwnPaper(node) {
    var root = document.getElementById('gh-root');
    for (var e = node.parentElement; e && e !== root; e = e.parentElement) {
      var s = getComputedStyle(e);
      if (s.backgroundImage !== 'none' || !/^(transparent|rgba\(0, 0, 0, 0\))$/.test(s.backgroundColor)) return true;
    }
    return false;
  }
  /** 選んだ範囲のうち見えている字を、行ごとの四角にまとめる（ルビの読みは除く） */
  function linesOf(range) {
    var root = document.getElementById('gh-root'), lines = [], last = null;
    if (!root.contains(range.startContainer)) return lines;
    var walk = document.createTreeWalker(root, NodeFilter.SHOW_TEXT), r = document.createRange();
    walk.currentNode = range.startContainer;
    var n = range.startContainer.nodeType === 3 ? range.startContainer : walk.nextNode();
    for (; n && range.comparePoint(n, 0) <= 0; n = walk.nextNode()) {
      if (!range.intersectsNode(n) || !/\S/.test(n.data) || n.parentElement.closest('rt,rp')) continue;
      r.setStart(n, n === range.startContainer ? range.startOffset : 0);
      r.setEnd(n, n === range.endContainer ? range.endOffset : n.length);
      Array.prototype.forEach.call(r.getClientRects(), function (b) {
        if (!b.width || !b.height || b.right < 0 || b.left > innerWidth || b.bottom < 0 || b.top > innerHeight) return;
        if (last && sameLine(last, b)) {
          last.left = Math.min(last.left, b.left);
          last.top = Math.min(last.top, b.top);
          last.right = Math.max(last.right, b.right);
          last.bottom = Math.max(last.bottom, b.bottom);
        } else lines.push((last = { left: b.left, top: b.top, right: b.right, bottom: b.bottom }));
      });
    }
    return lines;
  }
  /** 行の太さの向きに重なり、続きの向きに離れすぎていなければ、同じ行 */
  function sameLine(a, b) {
    var across = look.vertical ? ['left', 'right'] : ['top', 'bottom'], along = look.vertical ? ['top', 'bottom'] : ['left', 'right'];
    var thick = Math.min(a[across[1]] - a[across[0]], b[across[1]] - b[across[0]]);
    var overlap = Math.min(a[across[1]], b[across[1]]) - Math.max(a[across[0]], b[across[0]]);
    return overlap > thick / 2 && Math.abs(b[along[0]] - a[along[1]]) < thick;
  }

  function nearest(x, y) {
    x = Math.min(Math.max(x, look.ms + 1), innerWidth - look.ms - 1);
    y = Math.min(Math.max(y, look.mt + 1), innerHeight - look.mb - 1);
    // 章の終わりのあとの空きや見開きのとじ目では、前の行から順に、近いほうを探す
    var ways = look.vertical ? [[6, 0], [-6, 0]] : [[0, -6], [-6, 0], [6, 0], [0, 6]];
    for (var i = 0; i * 6 < Math.max(innerWidth, innerHeight); i++) {
      for (var k = 0; k < ways.length; k++) {
        var r = document.caretRangeFromPoint(x + ways[k][0] * i, y + ways[k][1] * i);
        if (r && visible(r.startContainer, r.startOffset)) return r;
      }
    }
    return null;
  }
  window.addEventListener('click', function (e) {
    var had = down && down.had, still = down && Math.abs(e.clientX - down.x) + Math.abs(e.clientY - down.y) < 4;
    down = null;
    if (!had && !selected()) return;
    e.preventDefault();
    e.stopImmediatePropagation();
    if (had && still && !e.shiftKey) window.gh.clearSelection();
  }, true);
  // 絵やリンクは、つかんで動かさない（文字の選び始めになる）
  window.addEventListener('dragstart', function (e) { e.preventDefault(); });
  // コピーする文は、ハイライトと同じ取り出し方にする（ルビの読みを除く）
  window.addEventListener('copy', function (e) {
    var s = window.gh.selection();
    if (!s) return;
    e.preventDefault();
    e.clipboardData.setData('text/plain', s.text);
  });
  window.addEventListener('contextmenu', function (e) {
    e.preventDefault();
    send({ gh: 'menu', x: e.clientX, y: e.clientY, selection: window.gh.selection(), mark: window.gh.markAt(e.clientX, e.clientY) });
  });
})();
