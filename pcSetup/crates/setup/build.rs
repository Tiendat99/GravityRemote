fn main() {
    println!("cargo:rerun-if-changed=../../assets/app.ico");
    println!("cargo:rerun-if-changed=../../assets/app.manifest");

    if std::env::var_os("CARGO_CFG_WINDOWS").is_some() {
        let mut res = winresource::WindowsResource::new();
        res.set_icon("../../assets/app.ico");
        res.set_manifest_file("../../assets/app.manifest");
        res.set("ProductName", "Gravity Remote Setup");
        res.set("FileDescription", "Gravity Remote Setup & PC Connection Agent");
        res.set("OriginalFilename", "Gravity Remote Setup.exe");
        res.set("InternalName", "GravityRemoteSetup");
        res.set("CompanyName", "Remote Antigravity");
        if let Err(err) = res.compile() {
            println!("cargo:warning=winresource compile skipped: {}", err);
        }
    }
}
