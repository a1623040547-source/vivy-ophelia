# Ophelia

Open **Applications → Ophelia** in [Vivy](https://github.com/a1623040547-source/Vivy) and start a conversation. Messages use your configured model connection. Vivy keeps the conversation separate from your regular chats.

If you saved pages in an earlier version, **Saved pages** lets you read, revise or delete them. Ophelia does not attach these pages to chat messages.

Pages stay in Vivy’s local app storage. They are excluded from Android backup. Uninstalling Vivy removes them. You can share one reading-layout observation with Matsumoto for Vivy design tasks. Changing it requires a new grant. Revocation stops future reads. It cannot retract requests already sent. Other pages stay private.

## Development

Ophelia is a compiled Skill. Vivy pins this repository at `modules/ophelia`. Run `bash bench/book.sh` to check persistence and revisions. See [Vivy’s build instructions](https://github.com/a1623040547-source/Vivy/blob/dev/BUILDING.md) for the host build.

[MIT + No Claude 1.0](LICENSE)
