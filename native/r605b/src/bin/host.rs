fn main() {
    let args:Vec<_>=std::env::args_os().collect();
    if args.len()!=3 { std::process::exit(2); }
    let workers=args[2].to_str().and_then(|x|x.parse::<usize>().ok()).unwrap_or(0);
    match appforge_r605b::inventory(std::path::Path::new(&args[1]),workers) {
        Ok(row)=>println!("{row}"),
        Err(_)=>{eprintln!("R605B_SCAN_REJECTED");std::process::exit(1);}
    }
}
