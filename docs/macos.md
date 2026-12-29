# The factory on macOS

This page gathers the steps and the settings that are different on macOS. Read
[Getting started](getting-started.md) first.

## The program

- The native program `rossumworks-<version>-macos-arm64` needs Apple silicon and macOS 26 or later. On a Mac with
  an Intel processor, or with an older macOS, use the jar.
- When you download the program with a browser, remove the [quarantine flag](glossary.md):
  `xattr -d com.apple.quarantine <program>`. See [Getting started](getting-started.md).

## The commands

- The worker needs `claude`, `git`, `kill`, `tmux`, `jq`, `curl`, and `perl` on the `PATH`. macOS includes `perl`.
- Homebrew installs a missing command, for example `brew install tmux jq`.
- The script `tutorial/create-issues.sh` of the [tutorial](tutorial.md) needs bash 4 or later. macOS includes bash
  3.2, so run `brew install bash`.

## The button Terminal

The button Terminal opens a window on your Mac, attached to the live conversation. See
[Live mode](live-mode.md#terminal). The settings of this section are in the file `worker.yaml` in the work folder.
The default path is `~/.rossumworks/<owner>-<name>/worker.yaml`. Restart the worker after you change this file.

### The application Terminal

This is the default, and it needs no setting. When `worker.yaml` has no key `live.terminal-command`, the worker
opens a window of the application Terminal with `osascript`.

### iTerm

To use iTerm, add this text to `worker.yaml`. When the file has a key `live`, change that key. Do not add a
second one.

```yaml
live:
  terminal-command:
    - osascript
    - -e
    - |
      on run arguments
        set commandText to ""
        repeat with argument in arguments
          set commandText to commandText & quoted form of argument & space
        end repeat
        tell application "iTerm"
          set newWindow to (create window with default profile)
          tell current session of newWindow to write text commandText
          activate
        end tell
      end run
```

The worker adds the tmux attach command after the script. The script receives this command as its arguments, and
types it in the new window.

### The permission of macOS

The first time, macOS can ask for the permission to control Terminal or iTerm. Click Allow. macOS gives this
permission to the application that runs the worker.

To change the permission later, open System Settings, Privacy & Security, Automation.

### When no window opens

Read the note in the status comment of the issue. The link of Remote Control still works.

- **The note tells that `gnome-terminal` is missing.** `worker.yaml` contains the command of Linux, or the worker is
  the release 0.8.0 or older. These releases have no default for macOS. Remove the command of Linux, or use a newer
  version.
- **The note gives an exit code.** Make sure that macOS permits the control of the application. See
  [The permission of macOS](#the-permission-of-macos).
- **The live session did not show a Remote Control link in 90 seconds.** The release 0.8.0 and older releases do not
  know the trust prompt of Claude Code 2.1.357. Use a newer version. As an alternative, run `claude` one time in the
  folder `repository` of the work folder, and accept the prompt. This problem also occurs on Linux.
