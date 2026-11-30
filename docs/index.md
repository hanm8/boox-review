---
layout: default
title: Review AI agent output by hand on a BOOX e-ink tablet
description: BOOX Review sends documents and screen designs from Claude Code or Codex to a BOOX e-ink tablet. Mark them up with the pen and your handwritten feedback returns to the same conversation.
---

# Review what your AI agent wrote, by hand, on your BOOX

BOOX Review sends a long document or screen design from **Claude Code** or **Codex** to your ONYX BOOX e-ink tablet. You mark it up with the pen, and the agent gets your handwritten feedback in the same conversation: the unchanged original plus an image of each marked page.

It is free and open source under the MIT License. [Get it on GitHub](https://github.com/hanm8/boox-review).

## The problem it solves

Coding agents write long plans, specs, READMEs and screen designs, and you have to review them.

- **Pointing at things in words is slow and ambiguous.** "The second sentence of the third paragraph under Install" takes longer to type than to circle. For a screenshot or UI mock-up there is often no good way to say where at all.
- **Long documents are tiring to read on a monitor.** E-ink is better for reading, but notes made on a tablet stay there, cut off from the conversation that produced the document.
- **Handwriting in third-party apps on BOOX is usually laggy.** BOOX Review uses the tablet's native ink, so writing feels like BOOX Notes.

## How it works

1. Run `/send-to-boox plan.md` in Claude Code or Codex.
2. Open the file on the tablet and write on it: circle, underline, cross out, note in the margin.
3. Tap **Send back**. The agent receives your marks with the original and can act on them.

Markdown, PNG, JPEG and WebP are supported. Files travel between your Mac and the tablet only over your own network, and marking works offline.

## Guides

- [How to review Claude Code or Codex output on a BOOX tablet]({{ "/review-ai-agent-output-on-boox" | relative_url }})
- [Why pen input lags in third-party BOOX apps, and how to fix it]({{ "/boox-pen-latency" | relative_url }})

## What you need

- A Mac running the BOOX Review menu bar app.
- A BOOX tablet with a stylus. Tested on a Go 10.3 Lumi with Android 15.
- Claude Code or the Codex CLI.

[Installation instructions](https://github.com/hanm8/boox-review#install-on-the-mac)
