// Zygisk Detach module CLI. Modified by skofqq in 2026: the list is checked before it is written, replaced in
// one step and locked while it changes. Original: j-hc/zygisk-detach (Apache-2.0).
use std::error::Error;
use std::fmt::{Debug, Display};
use std::fs::{self, File};
use std::io::{self, Read, Write};
use std::os::fd::AsRawFd;
use std::panic::Location;
#[cfg(target_os = "android")]
use std::process::Command;
use std::process::ExitCode;

use termion::event::Key;
use termion::{clear, cursor, terminal_size};

mod colorize;
use colorize::ToColored;

mod menus;
use menus::Menus;

#[cfg(target_os = "android")]
const LOCK: &str = "/data/adb/zygisk-detach/lock";
#[cfg(target_os = "android")]
const MODULE_DETACH: &str = "/data/adb/zygisk-detach/detach.bin";
#[cfg(target_os = "android")]
const DETACH_TXT: &str = "/data/adb/modules/zygisk-detach/detach.txt";

#[cfg(target_os = "linux")]
const LOCK: &str = "lock";
#[cfg(target_os = "linux")]
const MODULE_DETACH: &str = "detach.bin";
#[cfg(target_os = "linux")]
const DETACH_TXT: &str = "detach.txt";

struct LocErr<E: Error> {
    source: E,
    loc: &'static Location<'static>,
}
impl<E: Error> Error for LocErr<E> {}
impl<E: Error> Debug for LocErr<E> {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "{}\r\nat {}", self.source, self.loc)
    }
}
impl<E: Error> Display for LocErr<E> {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        Debug::fmt(self, f)
    }
}
impl From<io::Error> for LocErr<io::Error> {
    #[track_caller]
    fn from(err: io::Error) -> Self {
        Self {
            source: err,
            loc: Location::caller(),
        }
    }
}
type IOResult<T> = Result<T, LocErr<io::Error>>;

fn main() -> ExitCode {
    std::panic::set_hook(Box::new(|panic| {
        let mut stderr = io::stderr();
        let _ = writeln!(stderr, "\r\n{panic}\r\n");
        let _ = writeln!(stderr, "This should not have happened.");
        let _ = writeln!(
            stderr,
            "Report at https://github.com/skofqq/zygisk-detach/issues"
        );
    }));

    #[cfg(target_os = "android")]
    if let Err(err) = fs::create_dir_all("/data/adb/zygisk-detach/") {
        eprintln!("ERROR: /data/adb/zygisk-detach: {err}");
        return ExitCode::FAILURE;
    }

    let mut args = std::env::args().skip(1);
    if let Some(cmd) = args.next().as_deref() {
        match cmd {
            "serialize" => {
                let Some(dtxt) = args.next() else {
                    eprintln!("ERROR: detach.txt path not supplied.");
                    return ExitCode::FAILURE;
                };
                let Some(dbin) = args.next() else {
                    eprintln!("ERROR: detach.bin path not supplied.");
                    return ExitCode::FAILURE;
                };
                if let Err(err) = serialize_txt(&dtxt, &dbin) {
                    eprintln!("ERROR: {err}");
                    return ExitCode::FAILURE;
                }
                println!("Serialized detach.txt");
                return ExitCode::SUCCESS;
            }
            "detachall" => {
                if args.len() == 0 {
                    eprintln!("ERROR: No Package name(s) was supplied.");
                    return ExitCode::FAILURE;
                }
                let apps: Vec<String> = args.collect();
                return finish(change_list(|list| *list = apps, true).map(|_| {
                    println!("Changes are applied. No need for a reboot!");
                }));
            }
            "detach" => {
                if args.len() == 0 {
                    eprintln!("ERROR: No Package name(s) was supplied.");
                    return ExitCode::FAILURE;
                }
                let apps: Vec<String> = args.collect();
                return finish(change_list(|list| list.extend(apps), false).map(|changed| {
                    if changed {
                        println!("Changes are applied. No need for a reboot!");
                    } else {
                        println!("already detached");
                    }
                }));
            }
            "reset" => {
                return finish(change_list(|list| list.clear(), true).map(|_| ()));
            }
            "reattach" => {
                let Some(pkg_name) = args.next() else {
                    eprintln!("ERROR: package name not supplied.");
                    return ExitCode::FAILURE;
                };
                return finish(
                    change_list(|list| list.retain(|app| *app != pkg_name), false).map(|changed| {
                        if changed {
                            println!("re-attached: {pkg_name}");
                        }
                    }),
                );
            }
            "list" => {
                return finish(read_list().map(|list| {
                    for app in list {
                        println!("{app}");
                    }
                }));
            }
            s => {
                eprintln!(
                    "\
Unexpected command: {s}
Accepted commands are: 'detach', 'detachall', 'reattach', 'reset', 'list', 'serialize'"
                );
                return ExitCode::FAILURE;
            }
        }
    }

    #[cfg(target_os = "android")]
    let _ = Command::new("magisk")
        .args(["--denylist", "rm", "com.android.vending"])
        .stdout(std::process::Stdio::null())
        .stderr(std::process::Stdio::null())
        .spawn()
        .and_then(|mut p| p.wait());

    let mut menus = Menus::new();
    let ret = match interactive(&mut menus) {
        Ok(()) => ExitCode::SUCCESS,
        Err(err) => {
            eprintln!("\rERROR: {err}");
            ExitCode::FAILURE
        }
    };
    menus.cursor_show().unwrap();
    ret
}

fn detach_bin_changed() {
    let _ = fs::remove_file(DETACH_TXT);
    let _ = kill_store();
}

fn finish(result: IOResult<()>) -> ExitCode {
    match result {
        Ok(()) => ExitCode::SUCCESS,
        Err(err) => {
            eprintln!("ERROR: {}", err.source);
            ExitCode::FAILURE
        }
    }
}

fn serialize_txt(txt: &str, bin: &str) -> IOResult<()> {
    let text = fs::read_to_string(txt)?;
    let mut apps: Vec<String> = Vec::new();
    for app in text
        .lines()
        .map(str::trim)
        .filter(|l| !l.is_empty() && !l.starts_with('#'))
    {
        println!("  '{app}'");
        apps.push(app.to_owned());
    }
    write_list(&apps, bin)
}

fn interactive(menus: &mut Menus) -> IOResult<()> {
    menus.cursor_hide()?;
    print!("zygisk-detach cli by github.com/j-hc\r\n\n");
    loop {
        match main_menu(menus)? {
            Op::DetachSelect => detach_menu(menus)?,
            Op::ReattachSelect => reattach_menu(menus)?,
            Op::Reset => {
                if change_list(|list| list.clear(), true)? {
                    text!(menus, "Reset");
                } else {
                    text!(menus, "Already empty");
                }
            }
            Op::CopyToSd => {
                #[cfg(target_os = "android")]
                const SDCARD_DETACH: &str = "/sdcard/detach.bin";
                #[cfg(target_os = "linux")]
                const SDCARD_DETACH: &str = "detach_sdcard.bin";
                match fs::copy(MODULE_DETACH, SDCARD_DETACH) {
                    Ok(_) => text!(menus, "Copied"),
                    Err(err) if err.kind() == io::ErrorKind::NotFound => {
                        text!(menus, "detach.bin not found");
                    }
                    Err(err) => return Err(err.into()),
                }
            }
            Op::Quit => return Ok(()),
            Op::Nop => {}
        }
    }
}

fn reattach_menu(menus: &mut Menus) -> IOResult<()> {
    let detached_apps = read_list()?;
    if detached_apps.is_empty() {
        text!(menus, "nothing is detached");
        return Ok(());
    }
    let list = detached_apps.iter().map(|e| e.as_str());
    let Some(i) = menus.select_menu(
        list,
        "Select the app to re-attach ('q' to leave):",
        "✖".red(),
        Some(Key::Char('q')),
    )?
    else {
        return Ok(());
    };
    let app = &detached_apps[i];
    change_list(|list| list.retain(|a| a != app), false)?;
    textln!(menus, "{}: {}", "re-attach".red(), app);
    Ok(())
}

fn invalid(message: String) -> io::Error {
    io::Error::new(io::ErrorKind::InvalidData, message)
}

/// An entry is a length byte and the name in UTF-16LE without the last zero byte.
fn parse_list(bytes: &[u8]) -> io::Result<Vec<String>> {
    let corrupted = || invalid("Corrupted detach.bin. Reset and try again.".into());
    let mut detached = Vec::new();
    let mut rest = bytes;
    while let Some((&len, tail)) = rest.split_first() {
        let name = tail.get(..len as usize).ok_or_else(corrupted)?;
        if len % 2 == 0 || name.iter().skip(1).step_by(2).any(|&b| b != 0) {
            return Err(corrupted());
        }
        let name: Vec<u8> = name.iter().step_by(2).copied().collect();
        let name = String::from_utf8(name).map_err(|_| corrupted())?;
        if !is_package_name(&name) {
            return Err(corrupted());
        }
        detached.push(name);
        rest = &tail[len as usize..];
    }
    Ok(detached)
}

fn serialize_list(apps: &[String]) -> io::Result<Vec<u8>> {
    let mut out = Vec::new();
    for app in apps {
        if !is_package_name(app) {
            return Err(invalid(format!("not a package name: '{app}'")));
        }
        out.push((app.len() * 2 - 1) as u8);
        for b in app.bytes() {
            out.extend([b, 0]);
        }
        out.pop();
    }
    Ok(out)
}

/// Up to 128 characters, so that the length fits its byte.
fn is_package_name(name: &str) -> bool {
    (1..=128).contains(&name.len())
        && name
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'.' || b == b'_')
}

fn read_list() -> IOResult<Vec<String>> {
    match fs::read(MODULE_DETACH) {
        Ok(bytes) => Ok(parse_list(&bytes)?),
        Err(e) if e.kind() == io::ErrorKind::NotFound => Ok(Vec::new()),
        Err(e) => Err(e.into()),
    }
}

/// Replaces the file in one step: a full disk or a reboot leaves either the old or the new list.
fn write_list(apps: &[String], path: &str) -> IOResult<()> {
    let bytes = serialize_list(apps)?;
    let temp = format!("{path}.tmp");
    let written = File::create(&temp)
        .and_then(|mut f| {
            f.write_all(&bytes)?;
            f.sync_all()
        })
        .and_then(|_| fs::rename(&temp, path));
    if written.is_err() {
        let _ = fs::remove_file(&temp);
    }
    Ok(written?)
}

/// Changes the list under a lock, so that two changes at once don't lose one of them. With [replace]
/// the old list doesn't matter and may be damaged. Returns whether anything changed.
fn change_list(change: impl FnOnce(&mut Vec<String>), replace: bool) -> IOResult<bool> {
    let lock = File::create(LOCK)?;
    // std's own File::lock isn't there on Android in every Rust version
    unsafe extern "C" {
        fn flock(fd: i32, operation: i32) -> i32;
    }
    const LOCK_EX: i32 = 2;
    if unsafe { flock(lock.as_raw_fd(), LOCK_EX) } != 0 {
        return Err(io::Error::last_os_error().into());
    }
    let before = match read_list() {
        Ok(list) => Some(list),
        Err(_) if replace => None,
        Err(err) => return Err(err),
    };
    let mut list = before.clone().unwrap_or_default();
    change(&mut list);
    let mut seen = std::collections::HashSet::new();
    list.retain(|app| seen.insert(app.clone()));
    if before.as_ref() == Some(&list) {
        return Ok(false);
    }
    write_list(&list, MODULE_DETACH)?;
    detach_bin_changed();
    Ok(true)
}

#[cfg(target_os = "linux")]
fn get_installed_apps() -> IOResult<Vec<u8>> {
    Ok("package:com.app1\npackage:org.xxx2\ncom.apppppppp.tooolonnggggtooolonnggggtooolonnggggtooolonngggg".as_bytes().to_vec())
}

#[cfg(target_os = "android")]
fn get_installed_apps() -> IOResult<Vec<u8>> {
    let op = Command::new("pm")
        .args(["list", "packages"])
        .stdout(std::process::Stdio::piped())
        .stderr(std::process::Stdio::piped())
        .output()?;
    if !op.status.success() {
        panic!("pm: '{}'", String::from_utf8_lossy(&op.stderr));
    }
    Ok(op.stdout)
}

#[derive(Clone, Copy)]
enum Op {
    DetachSelect,
    ReattachSelect,
    Reset,
    CopyToSd,
    Quit,
    Nop,
}

fn main_menu(menus: &mut Menus) -> IOResult<Op> {
    struct OpText {
        desc: &'static str,
        op: Op,
    }
    impl OpText {
        fn new(desc: &'static str, op: Op) -> Self {
            Self { desc, op }
        }
    }
    impl Display for OpText {
        fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
            write!(f, "{}", self.desc)
        }
    }
    let ops = [
        OpText::new("Detach", Op::DetachSelect),
        OpText::new("Re-attach", Op::ReattachSelect),
        OpText::new("Reset detached apps", Op::Reset),
        OpText::new("Copy detach.bin to /sdcard", Op::CopyToSd),
    ];
    let i = menus.select_menu_numbered(ops.iter(), Key::Char('q'), "- Selection:")?;
    use menus::SelectNumberedResp as SN;
    match i {
        SN::Index(i) => Ok(ops[i].op),
        SN::UndefinedKey(Key::Char(c)) => {
            text!(menus, "Undefined key {c:?}");
            Ok(Op::Nop)
        }
        SN::UndefinedKey(k @ (Key::Down | Key::Up | Key::Left | Key::Right)) => {
            text!(menus, "Undefined key {k:?}");
            Ok(Op::Nop)
        }
        SN::Quit => Ok(Op::Quit),
        _ => Ok(Op::Nop),
    }
}

fn detach_menu(menus: &mut Menus) -> IOResult<()> {
    let installed_apps = get_installed_apps()?;
    assert_ne!(installed_apps.len(), 0);
    let apps: Vec<&str> = installed_apps[..installed_apps.len() - 1]
        .split(|&e| e == b'\n')
        .map(|e| {
            e.get("package:".len()..)
                .expect("unexpected output from pm")
        })
        .map(|e| std::str::from_utf8(e).expect("non utf-8 package names?"))
        .collect();
    menus.cursor_show()?;
    let col = terminal_size().expect("could not get terminal size").0 as usize - 2;
    let selected = menus.select_menu_with_input(
        |input| {
            let input = input.trim();
            if !input.is_empty() {
                apps.iter()
                    .filter(|app| {
                        app.to_ascii_lowercase()
                            .contains(&input.to_ascii_lowercase())
                    })
                    .take(5)
                    .map(|s| &s[..col.min(s.len())])
                    .collect()
            } else {
                Vec::new()
            }
        },
        "↪".green(),
        "- app: ",
        None,
    )?;
    menus.cursor_hide()?;
    if let Some(detach_app) = selected {
        if detach_by_name(detach_app)? {
            textln!(menus, "{} {}", "detach:".green(), detach_app);
            textln!(menus, "Changes are applied. No need for a reboot!");
        } else {
            textln!(menus, "{} {}", "already detached:".green(), detach_app);
        }
    }
    Ok(())
}

fn detach_by_name(detach_app: &str) -> IOResult<bool> {
    change_list(|list| list.push(detach_app.to_owned()), false)
}

fn kill_store() -> IOResult<()> {
    unsafe extern "C" {
        fn kill(pid: i32, sig: i32) -> i32;
    }

    const PKG: &[u8] = b"com.android.vending";
    let mut buf = [0u8; PKG.len()];
    for proc in fs::read_dir("/proc")? {
        let mut proc = proc?.path();
        if !proc.is_dir() {
            continue;
        }
        proc.push("cmdline");
        let Ok(mut cmdline) = fs::OpenOptions::new().read(true).open(&proc) else {
            continue;
        };
        if !cmdline.read(&mut buf).is_ok_and(|n| n > 0) {
            continue;
        }
        if buf.eq(PKG)
            && let Some(pid) = proc.components().nth(2)
        {
            let pid = pid.as_os_str().to_string_lossy();
            let Ok(pid) = pid.parse::<i32>() else {
                continue;
            };
            unsafe { kill(pid, 9) };
        }
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    fn names(list: &[&str]) -> Vec<String> {
        list.iter().map(|s| s.to_string()).collect()
    }

    #[test]
    fn round_trip() {
        let apps = names(&["com.google.android.youtube", "a.b_C1", &"x".repeat(128)]);
        assert_eq!(parse_list(&serialize_list(&apps).unwrap()).unwrap(), apps);
        assert!(parse_list(&[]).unwrap().is_empty());
        // the format j-hc's module reads and writes
        assert_eq!(
            serialize_list(&names(&["a.b"])).unwrap(),
            [5, b'a', 0, b'.', 0, b'b']
        );
    }

    #[test]
    fn damaged_lists_are_refused() {
        let good = serialize_list(&names(&["a.b"])).unwrap();
        for tail in [
            &[0x50u8, 1, 2, 3][..],
            &[0],
            &[4, b'a', 0, b'b', 0],
            &[3, b'a', 1, b'b'],
        ] {
            assert!(parse_list(&[&good, tail].concat()).is_err(), "{tail:?}");
        }
    }

    #[test]
    fn bad_names_are_refused() {
        for name in ["", "a b", "a;reboot", "приложение", &"x".repeat(129)] {
            assert!(serialize_list(&names(&["a.b", name])).is_err(), "{name:?}");
        }
    }
}
