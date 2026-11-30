---
layout: page
title: How to review Claude Code or Codex output on a BOOX tablet
description: Step-by-step guide to sending a plan, spec or screen design from Claude Code or Codex to a BOOX e-ink tablet, annotating it by hand, and returning the handwritten feedback to the agent.
---

This guide shows how to read and annotate what an AI coding agent wrote on a BOOX e-ink tablet, and get your handwritten notes back to the agent, using [BOOX Review](https://github.com/hanm8/boox-review).

## When this helps

- The agent produced a long plan, spec or README and you want to read it away from the screen.
- You are reviewing a screenshot or screen design, where circling an element is clearer than describing it.
- You want to cross out, reorder or rewrite sentences the way you would on paper.

## One-time setup

1. On the Mac, clone the repository and run `./scripts/install.sh`. This builds the menu bar app, starts it at login, and installs the `/send-to-boox` command for Claude Code and Codex.
2. Build the tablet app with `./android/build.sh` and install `dist/BOOX-Review.apk` on the BOOX, for example with `adb install`.
3. In the Mac menu bar app choose **Reveal Pairing File…**, copy the file to the tablet over USB, and select it with **Pair Mac** in BOOX Review.

Keep the Mac and the tablet on the same network when sending and returning files.

## Review a document

1. In Claude Code, run `/send-to-boox path/to/plan.md`. In Codex, use `$send-to-boox` or `/prompts:send-to-boox path/to/plan.md`. You can also ask the agent to send "the plan we just discussed".
2. On the tablet, tap **Refresh** and open the file.
3. Write on the page with the pen. **Undo** removes the last stroke. Swipe a finger in from the right edge for the next page and from the left edge for the previous one.
4. Tap **Send back**.

## What the agent receives

The Mac saves the unchanged original and one image per marked page, then tells the conversation that sent the file where they are.

- **Codex** gets a queued message in the original thread.
- **Claude Code** gets the return with the session's next prompt, or when the session is resumed.

The agent reads the marked pages next to the original, summarizes your feedback, and makes the changes you clearly asked for. For anything it cannot read, it can show you the mark and ask.

## Tips

- Write a word or two beside a circle. "Move up" or "cut" is easier to act on than a bare mark.
- Drafts are saved on the tablet as you write, so you can put it down and finish later.
- If the tablet is offline when you tap **Send back**, the return waits and is delivered when the Mac is reachable.

## Related

- [Why pen input lags in third-party BOOX apps, and how to fix it]({{ "/boox-pen-latency" | relative_url }})
