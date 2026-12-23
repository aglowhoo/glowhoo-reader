fn main() {
    // スマホ版の読書画面のエンジンとフォントを、組み立てるときに取り込む（写さずにそのまま使う）
    for f in ["reader/reader.js", "reader/reader.html", "fonts/ShipporiMincho-Regular.ttf", "fonts/ZenKakuGothicNew-Regular.ttf"] {
        println!("cargo:rerun-if-changed=../../app/src/main/assets/{f}");
    }
    // 版はスマホ版とそろえる
    let gradle_file = "../../app/build.gradle.kts";
    println!("cargo:rerun-if-changed={gradle_file}");
    let gradle = std::fs::read_to_string(gradle_file).expect("app/build.gradle.kts");
    let number = |name: &str| {
        let line = gradle.lines().find_map(|l| l.trim().strip_prefix(&format!("val {name} = ")).map(str::to_owned));
        line.unwrap_or_else(|| panic!("{name} が見つかりません"))
    };
    println!("cargo:rustc-env=GLOWHOO_VERSION={}.{}", number("versionMajor"), number("versionMinor"));
    // Google にログインするための、デスクトップ用のクライアント（docs/oauth-setup.md の手順8）。
    // プロジェクトの外に置いてあり、ないときは空にする。その版は Google につなげない
    let home = std::env::var("USERPROFILE").unwrap_or_default();
    let client_file = std::path::Path::new(&home).join(".glowhoo-signing/client_desktop.json");
    println!("cargo:rerun-if-changed={}", client_file.display());
    let client = std::fs::read_to_string(client_file).unwrap_or_default();
    assert!(client.is_empty() || client.contains("\"installed\""), "client_desktop.json が「デスクトップ アプリ」のクライアントではありません");
    std::fs::write(std::path::Path::new(&std::env::var("OUT_DIR").unwrap()).join("google-client.json"), client).unwrap();
    // 画面（npm run build で作る）が変わったら、組み込み直す
    println!("cargo:rerun-if-changed=../dist");
    tauri_build::build()
}
