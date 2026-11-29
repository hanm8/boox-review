---
name: send-to-boox
description: Send a screen design, screenshot or Markdown file from this Claude Code session to the paired BOOX Review app. Handwritten feedback returns to this session.
argument-hint: "[file path or item description]"
---

# Send to BOOX

Send this item to my paired BOOX: $ARGUMENTS

Use the file the user selected or named. For a screen design available only as a running view, capture the requested screen as a PNG. For a conversation answer, save that answer as UTF-8 Markdown in your scratch directory. If the context identifies one current artifact, use it directly. Ask which to send only when the choice is ambiguous. Supported types are Markdown, PNG, JPEG and WebP up to 20 MiB.

Run this as the current user, with the file's absolute path:

```bash
"$HOME/.local/bin/boox-bridge" send "/absolute/path/to/file" --thread ${CLAUDE_SESSION_ID} --agent claude
```

A successful run prints `Queued … for BOOX review` and makes the file available in the tablet's inbox. Tell the user to tap Refresh in the tablet app if it is not listed. For first pairing, choose Reveal Pairing File in the Mac menu bar app, copy that file privately by USB and select Pair Mac on the tablet.

Feedback returns to this session by itself. After the user taps Send on the tablet, a message naming the folder of returned files appears with their next prompt here, or when this session is resumed. It includes the unchanged original and one PNG per marked page. Read both before interpreting marks or making edits. A forked session has a new ID and does not receive returns addressed to this one.
