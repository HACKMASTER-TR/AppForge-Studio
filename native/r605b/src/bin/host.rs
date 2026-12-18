use std::io::Write;
fn main() {
    let args:Vec<_>=std::env::args_os().collect();
    if args.len()!=3 && args.len()!=4 { std::process::exit(2); }
    let workers=args[2].to_str().and_then(|x|x.parse::<usize>().ok()).unwrap_or(0);
    let path=std::path::Path::new(&args[1]);
    if args.len()==4 {
        if args[3].to_str()!=Some("wire") {std::process::exit(2);}
        match appforge_r605b::inventory_wire(path,workers) {
            Ok(wire)=>std::io::stdout().lock().write_all(&wire).expect("wire output"),
            Err(_)=>{eprintln!("R605C_SCAN_REJECTED");std::process::exit(1);}
        }
    }else{
        match appforge_r605b::inventory(path,workers) {
            Ok(row)=>println!("{row}"),
            Err(_)=>{eprintln!("R605B_SCAN_REJECTED");std::process::exit(1);}
        }
    }
}
