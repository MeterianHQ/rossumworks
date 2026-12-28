# RossumWorks: why we think it's cool!

- **Live mode in tmux.** You open a live conversation with the agent of an issue. It is the same `claude`
  session, with its full context. You can use a terminal on the worker machine, a browser, or a phone. Then
  you give the issue back to the factory with one command.
- **The factory can call you.** A conversation is a normal state of the workflow. So the workflow itself can
  decide to stop and ask a human. You don't have to notice the problem and step in yourself.
- **A configurable workflow.** States, transitions, prompts, the build, limits and the merge mode all live in
  `.factory/factory.yaml`, in git. A loader checks the rules. Fabro is the closest peer, with a DOT graph.
- **A merge gate driven by risk.** A separate LLM session rates the risk and the size of each change. The
  factory merges by itself only when the risk is low and the change is small. Otherwise, it waits for a human.
  Our research found no other system that does this.
- **GitHub is the only database.** The worker keeps no state of its own. Labels, the assignee and a status
  comment hold everything. You can restart the worker or move it to a different computer, and you lose nothing.
- **More than one factory on one repository.** Each person runs a worker with their own token, and the
  assignee decides which factory owns an issue. To hand an issue to a colleague, you reassign it, and their
  factory continues from the branch. A local gatekeeper makes sure that one factory never overwrites another
  factory's commits. You don't need a shared server.
- **A changed issue needs approval again.** The factory stores a hash of the issue text it accepted. If
  someone edits the issue later, the work stops until a human approves the new text. The spec can't change
  silently, and nobody can steer the agent by editing the issue. *We haven't checked yet if this is unique.*
- **Separate reviews.** Each review is a new session that shares no context with the agent, and it is tied to
  the git tree hash of the change.
- **Limits that stop loops.** A state can allow only a fixed number of entries, for example three build
  failures. After that, the issue gets the badge "Blocked" and waits for a human, so it doesn't burn tokens forever.
- **The factory knows your budget.** On a subscription, it reads the usage windows and stops new sessions at
  a threshold. With an API key, it stops at a daily budget.
- **It runs the standard `claude` CLI.** It uses your subscription by default, with no extra service in
  between. It ships as native programs for Linux and macOS. Note that the legal page says the Anthropic terms
  are not clear about a subscription used from a script: read the [legal considerations](docs/legal-considerations.md)
  first
