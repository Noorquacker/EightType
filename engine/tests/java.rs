//! Uses the library through `SwipeKeyboard.java`, as the app does. Needs a JDK.

use std::path::Path;
use std::process::Command;

fn run(command: &mut Command) {
    let out = command.output().unwrap_or_else(|e| panic!("{command:?}: {e}"));
    assert!(out.status.success(), "{}{}", String::from_utf8_lossy(&out.stdout), String::from_utf8_lossy(&out.stderr));
}

fn jdk(tool: &str) -> Command {
    match std::env::var_os("JAVA_HOME") {
        Some(home) => Command::new(Path::new(&home).join("bin").join(tool)),
        None => Command::new(tool),
    }
}

#[test]
fn java_binding() {
    // `cargo test` alone leaves an old library there.
    run(Command::new(env!("CARGO")).args(["build", "--lib"]));
    let temporary = Path::new(env!("CARGO_TARGET_TMPDIR"));
    let (library, classes) = (temporary.with_file_name("debug"), temporary.join("java"));
    let sources = ["android/com/nqind/eighttype/engine/SwipeKeyboard.java", "tests/SwipeKeyboardTest.java"];
    run(jdk("javac").arg("-d").arg(&classes).args(sources));
    run(jdk("java")
        .arg(format!("-Djava.library.path={}", library.display()))
        .arg("-Xcheck:jni")
        .arg("-cp")
        .arg(&classes)
        .arg("SwipeKeyboardTest"));
}
