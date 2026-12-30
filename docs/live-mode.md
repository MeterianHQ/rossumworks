# Live mode

In live mode, you talk to the agent of an issue in a live conversation, through Remote Control of Claude Code.
Then you give the issue back to the factory. This page tells how you open, use, and end a live conversation.

Only the subscription has the live mode. The API key provider has none. See [Providers](providers.md).

The live mode needs `tmux` and `jq`. The worker does not start without them, also with an API key. In the
isolation mode `container`, `tmux` and `jq` run in the container of the issue, so the image must have them. The
terminal window then runs `docker exec` to attach. See [Container isolation](container-isolation.md).

## Open a live conversation

There are two ways to open a live conversation:

- You ask for it: you add the label `factory:enter` to the issue, or you click Terminal or Browser on its card.
  In these documents, this is an **Enter**.
- The agent asks you a question. In the default workflow, the question moves the issue to the state `live`.

After an Enter, the worker stops the running action at once. Only one process can use the session of the agent. The agent loses its current turn. Its changes stay in the worktree, and the action runs again after
the conversation. Then the worker removes the label, and moves the issue to the
[enter state](glossary.md). In the default workflow, this is the state `live`.

The state `live` has the action `conversation`. This action starts the session in tmux, with the same session ID as the agent:
`claude --resume <session ID> --remote-control "Fix #<n>"`. The worker answers the trust prompt on the tmux
screen. It never edits `~/.claude.json`.

Some cases need attention:

- The worker does not stop an action with no agent and no build, for example the merge call to GitHub. The
  conversation opens after this action ends.
- An Enter in the first seconds of a new session opens no conversation. Claude Code has no session file yet,
  so the session cannot resume. The worker writes a note in the status comment, and the agent starts again in a
  new session. Enter again when the card shows the buttons.
- The worker sees a click on the board in about 2 seconds. It sees a label that you add on GitHub at the next
  poll.

The link of the conversation goes into a comment on the issue. The status comment also shows the line
`Live conversation: <link>`. While the conversation is open, the worker starts no other action for the issue.

### The slots

An open live conversation holds the [slot](glossary.md) of its card, the same as each card that waits for you. Thus the factory takes no
new issue while you talk to the agent. See [Configuration](configuration.md).

- A question of the agent also opens a live conversation. An open question holds a slot until you answer it.
- After `/factory:continue`, the issue gets its slot again before any other issue.
- A live conversation that ended holds no slot. The button Stop does not wait for it, and a `/factory:continue`
  of another issue does not count it. The card still waits for you, so the card keeps its slot.
- When tmux cannot tell if a live conversation is open, the conversation keeps its slot. The log of the worker
  tells the reason. The worker continues with the other issues.
- When no slot is free for a `/factory:continue`, the card shows the note "The continue waits for a free slot of
  parallel-issues". The log of the worker tells which issues hold the slots. The log writes this line again only
  when the reason changes.
- When the factory stops or is stopped, a `/factory:continue` waits until you click **Start**. The card shows the
  note "The continue waits for the factory: the issue continues after you click Start."
- When you close an issue with an open live conversation, the worker closes the conversation at the next poll.
  The closed issue then holds no slot.
- A blocked card holds no slot. Thus `factory:enter` on a blocked card waits for a free slot. The label stays,
  and the worker opens the conversation at a later poll.
- A card in Queued has no agent session yet. Thus an Enter on this card opens no conversation and needs no slot.

## Where the conversation opens

You choose where the live conversation opens. The card has one button for each place. Each button has a tooltip
that tells what it does.

| Place | Where the conversation opens | Who opens it |
|---|---|---|
| Terminal | A terminal window on the machine of the worker, attached to the tmux session | The worker |
| Browser | A new tab of the browser that clicked, on the claude.ai conversation | The browser |

### Terminal

After the session shows its link, the worker runs the terminal command. The worker adds the tmux attach
command at the end of the terminal command.

- The command comes only from the configuration, never from a request. On Linux, the default is `gnome-terminal --`.
- On macOS, the default opens a window of the application Terminal. For iTerm and for the permission of macOS, see
  [The factory on macOS](macos.md).
- When the command does not start, the worker writes a note in the status comment and a warning in the log. The
  Remote Control link still works.
- Terminal needs a desktop session for the user of the worker. On Linux, it also needs `DISPLAY`.
- To close the window, type `Ctrl-b d`. Do not type `/exit`: it ends the session, and the issue does not
  continue.

To change the terminal command, set it in `worker.yaml`:

```yaml
live:
  terminal-command: [gnome-terminal, --]   # optional; the worker adds the tmux attach command at the end
```

The board shows Terminal only to a browser on the machine of the worker. The worker decides this from the
remote address of the request: `127.0.0.1` or `::1`. The worker applies the same rule when you click
the button.

> **Warning.** A reverse proxy or a tunnel on the same machine makes every device look local, for example
> `ssh -L`, `tailscale serve`, or `cloudflared`. Then Terminal opens windows on your desktop for a remote
> viewer. Do not use Terminal behind such a proxy.

### Browser

The click opens a new tab with a wait page: "The live conversation of #<n> opens…". The wait page asks the
worker for the link. When the link is ready, the tab goes to the claude.ai conversation. The tab goes only to a
link of Remote Control.

The first time, claude.ai can ask for a sign-in of the device. Browser also works on a phone.

### A label that you add on GitHub

When you add the label `factory:enter` on GitHub, no window and no tab opens. Open the link
in the comment of the issue. On a phone, tap the link in the comment. The worker always writes the comment with
the link, because the comment keeps the link on GitHub.

### See a session in tmux

The factory uses its own tmux server, never your default tmux server. Thus the token of the worker never goes
into the environment of your tmux server.

To see a session, run `tmux -L rossumworks attach -t factory-issue-<n>`. The factory turns on the mouse of each
session, so the mouse wheel scrolls the history. To select text for the clipboard, hold Shift. When two
terminals of different sizes attach to one session, tmux uses the smaller size.

In the isolation mode `container`, the tmux server runs in the container of the issue, so the command above
finds no session. Run this command:

```bash
docker exec -it rossumworks-<owner>-<name>-issue-<n> tmux -L rossumworks attach -d -t factory-issue-<n>
```

The name of the container is in lower case, for example `rossumworks-octocat-hello-world-issue-7`.

## The factory skill

In a live conversation, the agent has the skill `/factory:how-the-factory-works`. The skill tells the agent which
version of the definition applies, how the build runs, and what `/factory:continue` and Start again do. The agent
reads the skill when it needs these rules. You can also type its name to make the agent read it.

The worker writes the skill in the plugin of the live folder at each start. The other `claude` sessions, for
example the actions `coding` and `reviews`, do not have the skill.

At the start of the conversation, a hook of the factory tells the agent to write your decisions to
`.factory-work/decisions.md`. The agent writes them in its own words, so read the comment that the worker posts.
Wait for the end of the answer of the agent before you click Continue or Block on the board. The click ends the session
immediately, so the agent cannot write your last decision.

## Give the issue back to the factory

Type `/factory:continue` in the conversation. Do not type `/continue`: it is a command of Claude Code, and it
never reaches the factory.

A hook of the factory sees `/factory:continue` and writes the marker `<live-directory>/issue-<n>.continue`. The
marker is outside the worktree. The worker watches the live folder. It sees the marker in about 2
seconds, closes the session, and continues the work.

In the isolation mode `container`, the hook writes the marker in `/workspace/live` of the container of the issue.
The worker reads this folder with `docker exec` about every 2 seconds.

After `/factory:continue`:

- The action `conversation` sends the event `changed` when the files changed in live mode. Else, it sends
  `continue`.
- In the default workflow, `changed` goes to `build`, so the build and the reviews run again. `continue` goes
  to `previous`. This word means the last state with an action that does not wait for you. Thus the issue
  continues in the action that the Enter stopped.
- In a `coding` state, the agent continues with the prompt `continue`.
- The worker posts your decisions as a comment on the issue, so the reviews and the later sessions know them. The live
  agent writes them down. See [The owner comments](factory-definition.md#71-the-owner-comments).
- `/factory:continue` is never a merge approval. Only the label `factory:approve` approves a merge.
- The workflow can limit how many times an issue enters a state. The worker counts these entries. A return from
  the enter state does not set the counts to 0. A `continue` or an Enter from the [block state](glossary.md) sets
  them to 0. The return with `continue` to a [paused entry](glossary.md) does not count again. See [Factory definition](factory-definition.md).

The button Continue of the board and the label `factory:continue` do the same as `/factory:continue`. The worker sees
the label at the next poll.

## The live files and their security

The live folder is `live-directory` in `worker.yaml`. The default is `<work folder>/live`. The worker creates
it with the mode `0700`.

The worker stops with the exit code 1 when one of these rules fails:

- The live folder must be a real folder. The worker refuses a symbolic link.
- The user of the worker must own the live folder. The group and the other users must not write to it. To fix
  this, run `chmod 700 <live-directory>`.
- Each folder above the live folder must be safe. A folder is safe in these cases:
  - The group and the other users cannot write to it.
  - Only the private group of the user can write to it. The private group has the name of the user, and the
    folder belongs to the user.
  - It is a sticky folder of root or of the user, for example `/tmp`.
- For a symbolic link above the live folder, the worker checks the target of the link.
- To fix a folder above, run `chmod go-w <folder>`. You can also put the live folder in a private folder.

The worker writes the launch script `<live-directory>/issue-<n>.launch.sh` with the mode `0700`. The script
starts `claude` with `env -i` and `TERM=tmux-256color`. Thus the environment of the tmux server adds no
credential to the session.

In the isolation mode `container`, the live files and the launch script are in `/workspace/live` of the container
of the issue. They are not in the live folder of the machine. The worker writes them before each open.

## Limits

- A stop of the worker does not end the live conversation. The worker finds it again at its next start.
- A block ends the live conversation.
- A stop or a crash while a conversation opens can leave a session that is not in any status comment. The worker closes
  it before the next action of the issue, and writes a note in the status comment.
- A Remote Control session can reconnect only for about 4 hours. It ends after about 10 minutes without a network.
- When the session ends without `/factory:continue`, the issue stays in the state with the action
  `conversation`. The worker writes a note in the status comment. To open a new session, add the label
  `factory:enter`.
