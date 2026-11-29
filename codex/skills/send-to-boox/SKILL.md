---
name: send-to-boox
description: Send a screen design, screenshot or Markdown file from this Codex conversation to the paired BOOX Review app and route the returned original and markup back to this conversation.
---

# Send to BOOX

Use the file the user selected or named. For a screen design available only as a running view, capture the requested screen as a PNG. For a conversation answer, save that answer as UTF-8 Markdown under the user's task-specific scratch directory. If the context identifies one current artifact, use it directly. Ask which to send only when the choice is ambiguous.

Run `"$HOME/.local/bin/boox-bridge" send "/absolute/path/to/file"` as the current user. The native bridge reads the originating conversation UUID from CODEX_THREAD_ID. If it is absent, pass --thread with the verified current conversation ID. A successful enqueue makes the file available in the paired app's inbox. Tap Refresh in the tablet app if needed. For first pairing, choose Reveal Pairing File in the Mac menu bar app, copy that file privately by USB and select Pair Mac on the tablet.

Returned feedback includes the unchanged original and one PNG per marked page. Read both in the originating thread before interpreting marks or making edits.
