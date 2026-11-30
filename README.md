# BOOX Review

Review AI-written work by hand on an e-ink tablet. BOOX Review sends a Markdown file, screenshot or screen design from a Claude Code or Codex conversation to an ONYX BOOX tablet. You annotate it with the stylus, and your handwritten feedback returns to the same conversation: the unchanged original plus an image of each marked page.

Circle what is wrong, cross out a sentence or write in the margin. The coding agent sees exactly what you marked and where. Writing uses the tablet's native low-latency ink, so it feels like BOOX Notes.

## The problem

Coding agents now write long plans, specs, READMEs and screen designs, and you have to review them. Doing that by typing has three problems:

- **Pointing at things in words is slow and ambiguous.** "The second sentence of the third paragraph under Install" takes longer to type than to circle, and for a screenshot or UI mock-up there is often no good way to say where at all.
- **Long documents are tiring to read on a monitor.** An e-ink tablet is better for reading, but notes made there stay there. Exporting an annotated PDF and attaching it by hand loses the link to the conversation that produced the document.
- **Handwriting in third-party apps on BOOX is usually laggy.** Only BOOX's own apps get the firmware's instant ink by default, so annotating in anything else feels a step behind the pen. See [why pen input lags in third-party BOOX apps and how to fix it](docs/boox-pen-latency.md).

## What BOOX Review does about it

- **One command sends the file.** `/send-to-boox` in Claude Code or Codex puts the current Markdown file, screenshot or design in the tablet's inbox.
- **You mark it up like paper.** Circle, underline, cross out and write in the margin with native low-latency ink. Strokes stay on a separate layer, so the original is never altered.
- **Feedback returns to the conversation that asked.** One tap sends back the unchanged original and an image of each marked page, and the agent reads your handwriting in context.
- **It works offline and on your own network.** Pages you have opened can be marked without a connection, returns wait on the tablet until the Mac is reachable, and files travel between the Mac and tablet only over your LAN.

## Install on the Mac

Use a local checkout on macOS 13 or newer with Xcode Command Line Tools (Swift 5.9+) and a signed-in Codex CLI, Claude Code, or both. From the checkout run:

```sh
./scripts/install.sh
```

The installer builds an ad-hoc signed menu bar app, installs the Codex command and skill and the Claude Code `/send-to-boox` plugin, and starts the app at login using a user LaunchAgent. Keep the checkout in place. The command link and LaunchAgent point to the built app in this repository.

Click the **pencil icon** in the menu bar to see the listening port and review counts. **Open Review Folder** opens Finder. **Reveal Pairing File…** prepares the private file used to pair a tablet. **Stop and Disable at Login** stops the listener and turns off automatic startup. To enable it again, run `~/.local/bin/boox-bridge start`.

## Install on BOOX and pair

Build the APK with `./android/build.sh` (see [Development](#development)); it is written to `dist/BOOX-Review.apk`. The APK is not kept in this repository because it bundles the BOOX Pen SDK. Install it on a BOOX running Android 8 or newer. With USB debugging enabled and the Mac authorized you can run:

```sh
adb -d install -r dist/BOOX-Review.apk
```

Choose **Reveal Pairing File…** on the Mac and transfer the file privately to your tablet over USB. In BOOX Review tap **Pair Mac** and select it. Keep both devices on the same LAN for transfers. The Android app pins the Mac's certificate. If the Mac's LAN address changes, reveal and import a fresh pairing file.

Existing users upgrading from the Python MVP keep their tablet installation, original pairing, inbox and returned files. Stop the old service before running the installer.

## Review a file

1. Use `$send-to-boox` or `/prompts:send-to-boox README.md` in Codex, or `/send-to-boox README.md` in Claude Code. The Mac stores the selected file and originating conversation ID.
2. Tap **Refresh** in the BOOX inbox and open the file. Write directly on the page with the pen. **Undo** removes the last stroke on the current page. To turn pages, swipe a finger inward from the right edge for the next page or from the left edge for the previous one, or tap **‹** and **›**. On the first page, a left-edge swipe returns to the inbox.
3. Tap **Send back**. The Mac checks the returned original and saves the markup. For Codex it queues a message in the originating thread; a queue receipt confirms submission and the thread may process it later. For Claude Code the return waits on the Mac until that session's next prompt or resume.

On BOOX tablets the firmware draws the ink while you write. Review requests pencil input through the official Pen SDK, checks that the e-ink panel entered handwriting mode and keeps drawing inside the page bounds. The SDK reaches BOOX's hidden framework classes by reflection, which Android 11 and newer refuse, so Review lifts that check at startup with [AndroidHiddenApiBypass](https://github.com/LSPosed/AndroidHiddenApiBypass). No adb setting is needed. Google Play rejects apps that use this library, so the APK is for sideloading. When firmware still declines handwriting mode, Android 10 and newer use a slower front-buffer preview. Completed strokes are saved on a background thread. [BOOX Pen SDK guide](https://github.com/onyx-intl/OnyxAndroidDemo/blob/master/doc/Onyx-Pen-SDK.md) · [Android low-latency drawing](https://developer.android.com/reference/androidx/graphics/lowlatency/LowLatencyCanvasView)

BOOX and Android gesture navigation claim side-edge swipes as Back. While a file is open, Review treats that Back as a page turn in the direction of the swipe. The Back button and other Back gestures still return to the inbox.

Earlier versions could send a page to BOOX Gallery for editing. That button is gone now that direct writing is fast. Drafts that contain Gallery pages still open and send.

In Claude Code, `/send-to-boox` records the session ID with the review. A hook in the same plugin runs `boox-bridge claude-hook` when a session starts or resumes and on each prompt. It adds any return addressed to that session to the conversation once, with the folder of returned files. Nothing runs unattended, and a forked session has a new ID and does not receive the original session's returns. Start a new Claude Code session after installing so the plugin loads.

Markdown, PNG, JPEG and WebP inputs are supported up to 20 MiB. Previously opened pages work offline. The Android outbox retries delivery when the Mac becomes reachable. BOOX app freezing can suspend background retries.

## Repository

| Location | Contents |
| --- | --- |
| [mac/](mac/) | Swift package using AppKit, Network.framework, Security, CryptoKit and SQLite, with a pinned ZIPFoundation dependency |
| [android/](android/) | Native Android reader, pen layer, outbox, manifest and build script |
| [codex/prompts/](codex/prompts/) | Slash command |
| [codex/skills/](codex/skills/) | Skill instructions and composer metadata |
| [claude/send-to-boox/](claude/send-to-boox/) | Claude Code plugin: `/send-to-boox` skill and the hook that collects returns |
| [scripts/](scripts/) | macOS build and user installation |
| `dist/` | Build output, not tracked: the sideloadable Android APK and the Mac application |

## Development

```sh
./scripts/build-mac.sh
swift test --package-path mac
./android/build.sh
```

The Android script uses JDK 21, the Gradle wrapper, Android SDK Platform 37 and Build Tools 36.0.0. Set `ANDROID_HOME` to your Android SDK directory. Set `ANDROID_BUILD_TOOLS` to select a different installed APK signer. Gradle downloads the BOOX Pen SDK from BOOX’s Maven repository on the first build. It builds a locally signed test APK at `dist/BOOX-Review.apk`. Reuse your private signing key to update an installed build. The CommonMark parser and its license are in [android/vendor/](android/vendor/).

The service keeps its private token, certificate, SQLite database and review files under `~/Library/Application Support/BOOX Review`. The only files installed into Codex are the command and skill. Claude Code gets the plugin folder at `~/.claude/skills/send-to-boox`. No pairing credentials, Android signing keys or user reviews belong in Git.

## License

BOOX Review's own code is released under the [MIT License](LICENSE). A built APK also contains third-party components under their own terms: the BOOX Pen SDK (ONYX), [AndroidHiddenApiBypass](https://github.com/LSPosed/AndroidHiddenApiBypass) (Apache-2.0), AndroidX (Apache-2.0) and [CommonMark](android/vendor/LICENSE-commonmark.txt) (BSD-2-Clause). The Mac app uses ZIPFoundation (MIT).
