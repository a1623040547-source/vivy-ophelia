# Ophelia

Open **Applications → Ophelia** in [Vivy](https://github.com/a1623040547-source/Vivy) and start a conversation. Messages use your configured model connection. Vivy keeps the conversation separate from your regular chats.

Tap the bookmark under a reply to keep the text of that exchange in **My book**. You can revisit a thought, revise it or delete the page. The original conversation stays intact. To discuss a page, choose **Quote in chat** and review the excerpt. You can remove it before sending. Only that excerpt goes to your configured model with the next message. Removing the page cannot recall text already sent.

Pages stay in Vivy’s local app storage. They are excluded from Android backup. Uninstalling Vivy removes them. If you kept a reading-layout observation in an earlier version, you can share it with Matsumoto for Vivy design tasks. Changing it requires a new grant. Revocation stops future reads. It cannot retract requests already sent. Other pages stay private.

## Development

Ophelia is a compiled Skill. Vivy pins this repository at `modules/ophelia`. Run `bash bench/book.sh` to check persistence and revisions. See [Vivy’s build instructions](https://github.com/a1623040547-source/Vivy/blob/dev/BUILDING.md) for the host build.

[MIT + No Claude 1.0](LICENSE)
