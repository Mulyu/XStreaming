---
name: design
description: This project's architecture and file-placement principles, summarized in .claude/knowledge/architecture.md. Load before any task that changes code in this repo -- adding, moving, renaming, or refactoring a file, or deciding where new code belongs -- so file placement and dependencies follow the architecture rather than whatever felt convenient.
---

# Design principles

Read `.claude/knowledge/architecture.md` (repo root) for the package layout, the app shell and the rules on dependencies between features before placing, moving, or importing anything.

## How to apply it here

- **New code**: put it in the feature package it belongs to, reach other features only through their contract files, and add routes through `Routes`.
- **A small fix in existing code**: leave the file where it is; don't drag restructuring into an unrelated bug fix.
- Never mass-restructure the tree on your own initiative. That's a large, explicit decision made and sequenced with the user, not something to start opportunistically mid-task.
