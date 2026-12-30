# Ophelia

Open **Applications → Ophelia** in [Vivy](https://github.com/a1623040547-source/Vivy) and start a conversation. Messages use your configured model connection. Vivy keeps the conversation separate from your regular chats.

Open **Bookshelf** to read and correct chapters drawn from your conversations. You can request a review once or opt in to automatic writing. A review sends up to six recent messages you wrote and relevant book titles to your configured model. It can leave the shelf unchanged. Attachments stay out of the writing request.

In **Bookshelf → Personal notes**, choose an exchange to preview it. Only **Save privately** keeps it. A saved reply is separate from a preference. Quoting one in chat lets you review or remove it before sending. Correcting a chapter never edits the original conversation.

Pages stay in Vivy’s local app storage. They are excluded from Android backup. Uninstalling Vivy removes them. In **Bookshelf → Personal notes**, save a private design note, then review and share it with Matsumoto for either reading layout or interaction design in Vivy. Only one revision for one purpose is available at a time. Changing it requires a new grant. Revocation stops future reads. It cannot retract requests already sent. Other pages stay private. Builds that only understand reading layouts cannot open a book containing interaction design notes.

## Development

Ophelia is a compiled Skill. Vivy pins this repository at `modules/ophelia`. Run `bash bench/book.sh` to check persistence and revisions. See [Vivy’s build instructions](https://github.com/a1623040547-source/Vivy/blob/dev/BUILDING.md) for the host build.

[MIT + No Claude 1.0](LICENSE)
