# How this factory compares to others

This page compares RossumWorks with thirteen other tools that give work to AI coding agents. It tells what each
tool does, and where each tool is better or worse than RossumWorks. It does not recommend one tool. A short
list of other projects and some links to other lists of tools are at the end.

The research date is 2026-12-01. The facts come from primary sources: the GitHub repository of each tool, its
documents, its website, or a post of its author. The star counts and the release data come from the GitHub API
on the research date. When a source does not give a fact, the table says "Not documented". These tools change
fast, so check the sources before you decide.

In this page, a **task** is one unit of work that a tool gets, for example an issue, a ticket, a prompt, or a
specification. A **coding agent** is an AI program that writes code, for example Claude Code or Codex. In the
section of another tool, "agent" means a coding agent of that tool. The facts about RossumWorks come from its
own documents in this repository.

## The comparison points

| Point | What it tells |
|---|---|
| Type and license | Open source tool, source-available tool, or commercial product, and the license. |
| Where it runs | The machine that runs the tool and the agents: your computer, your server, or the cloud of a vendor. |
| Input of work | How you give a task to the tool. |
| Agents and models | The coding agents and the AI models that the tool can use. |
| Tracker and source control | The issue trackers and the git hosts that the tool reads and writes. |
| State | Where the tool keeps the progress of each task. |
| Workflow | The steps of a task, and how you change them. |
| Parallelism and isolation | How many tasks run at the same time, and how the tool separates them. |
| Quality gates | The checks that a change must pass before the merge. |
| Human control | Where a person approves, and when the tool merges without a person. |
| Team use | How more than one person uses the tool. |
| Observability | How you see the work: a web page, a terminal view, or logs. |
| Cost model | What you pay for: the tool, the AI models, and the machines. |
| Maturity | The creation date of the repository, the last release, the stars, and the stated stability. |

## Types of tool

The tools of this page follow four types of architecture. The lists come from the facts of this page. Many
tools fit more than one type.

### Workflow-driven

A workflow that you define drives each task through fixed stages and gates.

```mermaid
flowchart LR
    S[Specification] --> P[Plan] --> B[Build] --> T[Test] --> D[Ship]
    T -->|Rework| B
```

- **Fabro:** a DOT graph that you write.
- **Zeroshot:** a JSON graph that the engine enforces.
- **Machinist:** pipelines of steps in YAML.
- **Gas City:** formulas that run as graphs.
- **RossumWorks:** the states, the transitions, and the prompts in `.factory`.
- **AI-DLC:** 5 phases and 33 stages, with 11 workflow profiles that you can change.

### Swarm-driven

A coordinator gives work to agents with different roles. The agents share one project state.

```mermaid
flowchart TD
    O[Orchestrator] --> A[Architect]
    O --> D[Developer]
    O --> T[Tester]
    O --> R[Reviewer]
    A --> S[Shared project state]
    D --> S
    T --> S
    R --> S
```

- **Gas Town and Gas City:** the Mayor and many worker agents, with state in Beads.
- **SWE-AF:** a fixed team of roles, from the product manager to the verifier.
- **Loki Mode, in part:** it selects specialist reviewers for a review council. Its current README describes one
  loop for each run, not a swarm.

### Backlog-driven

The tool reads tasks from a tracker, and gives each task to an agent in a separate workspace.

```mermaid
flowchart LR
    I1[Issue 1] --> A1[Agent sandbox] --> P1[Pull request]
    I2[Issue 2] --> A2[Agent sandbox] --> P2[Pull request]
    I3[Issue 3] --> A3[Agent sandbox] --> P3[Pull request]
```

- **RossumWorks:** GitHub issues with the label `factory` that are assigned to the GitHub account of the
  token, one git worktree for each issue.
- **OpenAI Symphony:** issues of Linear and other trackers, one workspace folder for each issue.
- **Machinist:** GitHub issue labels and Linear issues, among other triggers.
- **Open SWE:** GitHub issues, Linear, and Slack, one sandbox for each thread.
- **Open-Inspect:** Linear issues and GitHub, but its center is the interactive session.
- **Factory.ai:** delegation from Linear and Jira, among other sources.
- **Loki Mode, in part:** a container can work each GitHub issue with a label.

### Specification-driven

A person writes the intent and the acceptance criteria. The agents repeat the work until the criteria pass.

```mermaid
flowchart LR
    S[Specification] --> G[Generate] --> E{Evaluate}
    E -->|Criteria not met| G
    E -->|Criteria pass| A[Accept]
```

- **Ouroboros:** an interview, a specification, and an evaluation against it.
- **OctopusGarden:** a specification and holdout scenarios, with a score from an LLM judge.
- **AI-DLC:** an intent, then requirements, user stories, and a design, before the code.
- **Loki Mode, in part:** a delivery contract and checks from the task, before the code.
- **SWE-AF, in part:** a verifier checks the acceptance criteria of the plan.

RossumWorks is not specification-driven. The agent reads the title and the text of the issue, and the gates
check the build and the reviews, not acceptance criteria ([FAQ](faq.md)).

## Summary tables

The tables have short cells. The section of each tool gives the details and the sources.

### Product, location, and input

| Tool | Type and license | Where it runs | Input of work | Agents and models | Tracker and source control |
|---|---|---|---|---|---|
| RossumWorks | Open source, MIT | Your Linux or Mac computer. A cloud VM is possible, but not recommended. No Windows. | A GitHub issue with the label `factory` that is assigned to the GitHub account of the token | Claude only, through the `claude` CLI. One model for all sessions. | GitHub only |
| Fabro | Open source, MIT | A Fabro server: your laptop, your Docker host, or Railway. Sandboxes: local, Docker, or Daytona VMs. | A workflow graph and a goal, from the CLI, the web UI, or the REST API | Its own agent loop on many LLM APIs (Anthropic, OpenAI, Gemini, OpenRouter, and others). Other agents through ACP. | GitHub (pull requests, auto-merge). Slack. |
| Loki Mode | Source-available, BUSL-1.1 | Your Mac or Linux computer, Docker, or GitHub Actions | A text task, a PRD file, or a GitHub, GitLab, or Jira issue. Linear through a tracker setup. | Claude Code by default. opencode for other models, also local models. | GitHub, GitLab, Jira, Linear, Slack |
| Zeroshot | Open source, MIT, with a paid hosted Platform | Your computer, your Docker host, or the zeroshot Platform | A prompt in your agent or the CLI. A GitHub issue or pull request URL. | Claude Code, Codex, Copilot CLI, Pi, Antigravity, and others. One agent and model for each step. | GitHub, GitHub Enterprise, GitLab |
| Ouroboros | Open source, MIT | Your computer (macOS, Linux, WSL 2). Native Windows is experimental. | A goal in plain words. An interview turns it into a specification. | 14 or more agent runtimes, for example Claude Code, Codex CLI, Gemini CLI, and Kiro CLI | Not documented in the core. Separate plugins for pull requests and Jira. |
| OctopusGarden | Open source, MIT | Your computer, with Docker for the build | A specification in Markdown and holdout scenarios in YAML. An interview can draft the specification. | Its own calls to the Anthropic or OpenAI API, also Ollama. A cheap model first, a stronger model on a stall. | Not documented |
| AI-DLC | Open source, MIT-0. By AWS Labs. | Inside your coding agent, on macOS, Linux, WSL, or Windows | A request to the `/aidlc` command, for example "Build a REST API". The agent asks you questions. | Claude Code, Kiro, Codex CLI, Cursor, opencode, and GitHub Copilot. The model of your agent. Claude Opus 4.8 is recommended. | Not documented |
| OpenAI Symphony | Open source, Apache-2.0. A specification and a prototype implementation. | Your machine, as a long-running service | An issue in an active state on the tracker | Codex only, in app-server mode | Linear, GitHub Issues, Jira Cloud, Asana, GitLab |
| Machinist | Open source, MIT | A control plane and runners on your machines: Mac, VM, Docker, or Kubernetes | The web app, the run API, MCP, a schedule, a GitHub issue label, or a Linear issue | `claude`, `codex`, `pi`, or `agy`. One agent and model for each step. | GitHub, Linear |
| Open-Inspect | Open source, MIT | Your own cloud accounts: Cloudflare for the control plane, Modal, Daytona, E2B, or Boat for the sandboxes | The web UI, Slack, GitHub pull requests, Linear issues, webhooks, or a schedule | OpenCode or the Claude Agent harness. Claude, Codex, Grok, and OpenCode Zen models. | GitHub, GitLab, Linear, Slack |
| Open SWE (now Robin) | Open source, MIT | Managed Deep Agents of LangSmith, with LangSmith sandboxes by default. Other sandbox providers and local runs are configurable. | The dashboard, GitHub issues and pull request conversations, Slack, Linear, or a schedule | Deep Agents with a model that you select, for example OpenAI (the default) or Anthropic. A separate model for subagents. | GitHub (GitHub App), Linear, Slack |
| Gas Town and Gas City | Open source, MIT | Your computer, in tmux or Docker. Gas City also runs agents as subprocesses, through ACP, or on Kubernetes. | Gas Town: a request to the Mayor agent, or beads. Gas City: `gc sling` with a task and a formula, schedules, or events. | Claude Code by default. Codex, Copilot, Gemini, Cursor, and others. | Beads, its own git-backed tracker. Git for the merges. Gas City formulas can open a pull request. |
| SWE-AF | Open source, Apache-2.0 | An AgentField control plane: your computer, Docker, or Railway | An API call, or `af call`, with a goal and a repository URL | Claude Code, OpenCode, Codex, AForge, and Command Code runtimes. A model for each role. API keys or a Claude subscription token. | GitHub (a draft pull request). No tracker. |
| Factory.ai | Commercial product. No open source license is stated. | The Factory app, the Droid CLI on your computer, and remote computers of Factory. On-premise options for Enterprise. | A session in the app or the CLI. Delegation from Slack, Linear, Jira, Teams, or Google Chat. Automations. | Droid, its own agent. Anthropic, OpenAI, Google, xAI, and open models. Your own keys (BYOK). | GitHub, GitLab, Linear, Jira, Slack |

### Workflow and control

| Tool | State | Workflow | Parallelism and isolation | Quality gates | Human control |
|---|---|---|---|---|---|
| RossumWorks | GitHub: a status comment, labels, and the assignee. No database. | States in `.factory`, in YAML and prompt files. You can change them. | 2 issues by default. One git worktree for each issue. On Linux, an optional Docker container for each issue. | Your build command, 4 reviews in new sessions, a risk check, and a merge gate | Merges only a small change with low risk. Else it waits for your approval. Live mode, with the subscription only. |
| Fabro | Git checkpoint branches and the event store of the server | A Graphviz DOT graph that you write | Parallel steps and runs. Docker or Daytona sandboxes. | The steps that you put in the graph: tests, linters, LLM judges | Approval steps in the graph. You can steer a running agent. Optional GitHub auto-merge. |
| Loki Mode | Files in `.loki/runs/`, and a local Control Plane | A fixed loop: contract, checks, implement, verify. A policy file sets the autonomy level. | Not documented in the README | Checks written before the code, a review council, and a signed receipt | Opens a pull request. A blocked run asks you one question. The merge goes through your branch rules. |
| Zeroshot | One SQLite file for each local run | A JSON graph that you write, or a template | Parallel steps. Optional git worktree. Docker or Platform targets. | Separate reviewer agents, script steps, end-to-end tests, and CI, as defined in the graph | Approval steps in the graph. Delivery can stop at a branch, a pull request, or a merge. |
| Ouroboros | Event store in SQLite | A fixed loop: interview, specification, run, evaluate, evolve | Not documented in the README | An ambiguity gate before the code, and a 3-stage evaluation against the specification | You answer the interview. You can force the ambiguity gate. |
| OctopusGarden | SQLite run history | A fixed loop: generate, build in Docker, validate, score, feed back | Not documented | Holdout scenarios that the coding agent does not see, with a score of 0 to 100 from an LLM judge. The default threshold is 95%. | No human code review, by design. You write the specification and the scenarios. |
| AI-DLC | A state file and an audit trail, committed in the repository | 5 phases, 33 stages, and 11 workflow profiles. You can add stages, agents, and rules. | Units without dependencies build in parallel, each in its own git worktree, when the agent supports it | Reviewer agents, verification evidence, and a 134-event audit trail | Approval gates at each decision point. You answer the questions. Merge policy not documented. |
| OpenAI Symphony | The tracker and the file system. The scheduler state is in memory. | `WORKFLOW.md` in the repository: settings and a prompt | 10 agents by default. One workspace folder for each issue. Codex sandbox settings. | Not enforced by Symphony. The prompt asks the agent for proof, for example CI results. | The agent moves the issue to a handoff state, for example "Human Review". |
| Machinist | SQLite or PostgreSQL on the control plane | Pipelines of steps in YAML files that you can change | Runners with slots. Optional Docker with gVisor, or Kubernetes. | Test steps, a merge gate with a risk level, CI checks, and optional cross-model review | Auto-merge is on by default for low risk with passed checks. Approval steps. Observe mode. |
| Open-Inspect | SQLite in Cloudflare Durable Objects, and Cloudflare D1 | Interactive sessions, automations, and shared skills. Not documented as a pipeline. | One cloud sandbox for each session. Parallel sub-tasks in separate sandboxes. | Not documented as fixed gates. A GitHub bot can review pull requests. | You work with the agent in the session. Not documented for the merge. |
| Open SWE (now Robin) | LangGraph thread state, and the tables of its backend | Not a fixed pipeline: plan, implement, validate, and deliver a pull request, then follow the review and CI | Independent threads in parallel. A persistent Linux sandbox for each thread. Subagents. | Focused validation, automatic or on-demand reviews, and CI monitoring | Approval prompts guard detected git pushes. A Slack review merges a pull request when people approve. |
| Gas Town and Gas City | The Beads ledger (Dolt) and git worktrees | Formulas in TOML files. Gas City lets you build your own roles and formulas. | Gas Town: 20 to 30 agents, as stated. Gas City: the ready steps go to many agents at the same time. | A merge queue with verification gates (Gas Town). Review steps in formulas (Gas City). | Agents escalate a blocker to the Mayor and to you |
| SWE-AF | The AgentField control plane (PostgreSQL in the Railway setup) | A fixed team of roles: product manager, architect, tech lead, coders, reviewers, QA, merger, and verifier | Coders in parallel, each in a separate git worktree. More than one repository in one build. | A reviewer and QA for each planned issue, and a verifier for the acceptance criteria | Ends with a draft pull request. Approval steps are not documented. |
| Factory.ai | The cloud of Factory. Not documented in detail. | Automations, Missions, and prompts. Not a state machine. | Missions run more than one agent. Remote computers. | QA validation in Missions. Review automations. | You approve the plan of a Mission. Delegations start with no approval step. |

### Team, visibility, cost, and maturity

| Tool | Team use | Observability | Cost model | Maturity on 2026-12-01 |
|---|---|---|---|---|
| RossumWorks | One worker for each person. The assignee selects the factory, and with a [feature factory](feature-factory.md), the parent of the issue also selects it. | The board of each worker, the status comment, and `events.jsonl` | Free. Your Claude subscription or Anthropic API key. A daily budget with an API key, and a usage threshold with the subscription. | Created 2026-11-01. v0.6.0 on 2026-11-27. 0 stars. |
| Fabro | GitHub sign-in in the web UI. For small teams, as stated. | A web UI with a board of runs, and an event API | Free. Your model API keys and your sandbox costs. | Created 2026-03-13. Last stable release v0.254.0 on 2026-06-04. Nightly pre-releases, last on 2026-11-20. 1,917 stars. |
| Loki Mode | Not documented | A local Control Plane UI, and the receipts | Free for the uses in the license. Your provider costs. No default spend cap. | Created 2025-12-26. v11.199.0 on 2026-11-29. 1,129 stars. |
| Zeroshot | Shared graphs on the Platform | `zeroshot ui`, JSON CLI output, and event streams | Free locally on your agent subscription. The Platform price depends on the parallel runs. | Created 2025-12-25. v17.5.0 on 2026-12-01. 2,257 stars. |
| Ouroboros | Not documented | A browser console and a terminal UI | Free. Your agent subscriptions or keys. | Created 2026-01-14. v0.65.7 on 2026-11-23. 6,395 stars. |
| OctopusGarden | Not documented | Terminal output, and the run history | Free. Your Anthropic or OpenAI API key. | Created 2026-02-28. v2.73.5 on 2026-03-18. No commits after that date. 65 stars. |
| AI-DLC | The state file and team knowledge in the repository. Questions for each role. A mob mode. | Your coding agent, the state file, and the audit trail | Free. The costs of your coding agent and model. | Created 2025-11-13. v2.11.5 on 2026-11-25. 6,347 stars. |
| OpenAI Symphony | Through the shared tracker. A multi-tenant control plane is a non-goal. | Structured logs. An optional dashboard and JSON API. | Free. Your Codex usage. | Created 2026-02-26. v0.0.3 on 2026-09-15. 28,242 stars. "Engineering preview". |
| Machinist | One control plane for the team, with invites and tokens | A web board, a spend dashboard, and Slack webhooks | Free. Your agent logins or API keys, and your machines. | Created 2026-07-16. v0.5.0 on 2026-11-22. 555 stars. "Early-access". |
| Open-Inspect | Single-tenant, for one organization. Shared sessions. | A web UI, and Slack | Free. Your cloud accounts and your model costs. | Created 2026-01-25. No releases. 3,517 stars. |
| Open SWE (now Robin) | GitHub, Slack, and Linear for a team. Private threads. | A dashboard, and LangSmith tracing | Free code. You need Managed Deep Agents of LangSmith. Its price is not in the README. Your model costs. | Created 2025-05-21. desktop-v0.3.21 on 2026-11-30. 11,279 stars. "Under active development". |
| Gas Town and Gas City | Federation of more than one Gas Town (Wasteland). Packs to share formulas (Gas City). | `gt feed` in the terminal, and the web dashboards of the two tools | Free. Your agent subscriptions. | Gas Town: created 2025-12-16, v1.2.1 on 2026-06-06, 18,959 stars. Gas City: created 2026-02-22, v1.5.1 on 2026-10-24, 1,606 stars. |
| SWE-AF | Not documented. One control plane can run many SWE-AF nodes. | Live progress in the `af` CLI, and a trail of artifacts | Free. Your LLM key or Claude subscription, and the host of the control plane. | Created 2026-02-04. No releases. 1,145 stars. "Public beta". |
| Factory.ai | Team, Business, and Enterprise plans, with SSO | The Factory app and the web app | From $0 (your own keys) to $200 a month for each person. Team and custom plans. | Commercial product. Release history not documented in the sources. |

## The tools

### RossumWorks

RossumWorks is the factory of this repository. A worker on your machine polls GitHub for issues with the label
`factory` that are assigned to the GitHub account of its token. It starts `claude` sessions to write, review,
and check the change, then opens and merges a pull request ([README](../README.md)). GitHub is the database:
the status comment, the labels, and the assignee hold the state.

- **Strengths:** No server and no database to operate. A fixed set of gates in the default workflow: the build
  command, four reviews, the risk check, and the merge gate ([FAQ](faq.md)). The workflow is configurable
  ([Factory definition](factory-definition.md)). More than one person can work on one repository, and the
  gatekeeper stops an unsafe push ([More than one factory](multiple-factories.md)). With the subscription, live
  mode lets you talk to the agent ([Live mode](live-mode.md)). A daily budget limits the cost of an API key,
  and a usage threshold limits the use of the subscription ([FAQ](faq.md)).
- **Limits:** Claude only, and one model for all sessions ([FAQ](faq.md)). GitHub only: no GitLab, Jira, or
  Linear ([FAQ](faq.md)). A machine must run the worker, and the documents do not recommend a cloud VM
  ([A worker on a cloud VM](cloud-worker.md)). No Windows ([README](../README.md)). By default, the agent works
  in a git worktree on your machine. On Linux, the isolation mode `container` runs each issue in a Docker
  container ([Container isolation](container-isolation.md)). The tool lists of `claude` limit its commands
  ([Configuration](configuration.md)). One repository for each factory, and no budget for one issue
  ([FAQ](faq.md)). The use of a subscription from a script has a legal risk
  ([Legal considerations](legal-considerations.md)). It is the youngest tool on this page.

### Fabro

[Fabro](https://github.com/fabro-sh/fabro) is a server that runs workflow graphs. You write each workflow in
the Graphviz DOT language. A node can be an agent, a shell command, or a human approval
([README](https://github.com/fabro-sh/fabro#readme)). A stylesheet routes each node to a model, also from
different vendors ([Models](https://github.com/fabro-sh/fabro/blob/main/docs/public/core-concepts/models.mdx)).

- **How it differs:** Fabro calls the LLM APIs with its own agent loop. RossumWorks starts the `claude` CLI.
  Fabro has no issue intake in its documents. RossumWorks starts from a GitHub issue.
- **Strengths:** A free-form graph, with loops, parallel steps, and human gates. Models of more than one vendor
  in one workflow. Docker and Daytona cloud sandboxes, with network controls
  ([Sandboxing](https://github.com/fabro-sh/fabro/blob/main/docs/public/administration/sandboxing.mdx)).
  Git checkpoints to resume a run. A web UI and a REST API.
- **Limits:** You must design the workflow graph yourself. The API backend needs API keys of the model
  vendors. Since June 2026, all releases are nightly pre-releases. The web UI needs the GitHub App mode
  ([GitHub](https://github.com/fabro-sh/fabro/blob/main/docs/public/integrations/github.mdx)).

### Loki Mode

[Loki Mode](https://github.com/asklokesh/loki-mode) is a CLI that turns a task, a PRD, or an issue into a
pull request. Each run writes checks before the code, verifies the change, and seals a signed receipt
([README](https://github.com/asklokesh/loki-mode#readme)). You can check the receipt offline with
`loki verify`.

- **How it differs:** Loki Mode is source-available, not open source. The
  [LICENSE](https://github.com/asklokesh/loki-mode/blob/main/LICENSE) is BUSL-1.1. It permits production
  use only for individual, non-commercial, internal-business, academic, and evaluation purposes. It changes
  to Apache 2.0 on 2030-03-19. RossumWorks is MIT.
- **Strengths:** Many inputs: text, PRD, and GitHub, GitLab, or Jira issues. More than one provider, also
  local models. A signed receipt of each run. A pull request that tells what is not proven. A cost cap with
  `--max-cost`.
- **Limits:** The license limits commercial use. No spend cap by default. The README does not document the
  number of parallel runs. The version number changes very often (v11.199.0), so the documents and the
  behavior can change fast.

### Zeroshot

[Zeroshot](https://github.com/the-open-engine/zeroshot) runs your process as a graph that the engine
enforces. The agent that writes the code does not approve it
([README](https://github.com/the-open-engine/zeroshot#readme)). The repository moved from `covibes/zeroshot`
to `the-open-engine/zeroshot`.

- **How it differs:** Zeroshot starts from a prompt in your agent or the CLI. It does not poll a tracker. It
  can read a GitHub issue URL with `--task-from`
  ([CLI reference](https://github.com/the-open-engine/zeroshot/blob/main/docs/zeroshot-cli.md)).
- **Strengths:** A different agent and model for each step. The engine checks a graph before the run, for
  example for unbounded loops. Resume from a checkpoint. Delivery to GitHub or GitLab. A local mode with no
  account and no telemetry. A Python SDK and a JSON-RPC API. You can steer a running agent with
  `zeroshot steer` ([README](https://github.com/the-open-engine/zeroshot#readme)).
- **Limits:** You define the process as a JSON graph. The hosted Platform has a price that the website does
  not publish ([zeroshot.sh](https://zeroshot.sh/)). To share graphs with a team, you use the Platform.

### Ouroboros

[Ouroboros](https://github.com/Q00/ouroboros) asks you questions until the goal is clear. Then it writes a
specification with acceptance criteria, gives it to your coding agent, and checks the result against the
specification ([README](https://github.com/Q00/ouroboros#readme)). A different project with the same name
exists at `razzant/ouroboros`. That project is a self-modifying agent, not a coding factory.

- **How it differs:** Ouroboros works on the quality of the specification before the code. RossumWorks
  starts from the text of an issue and does not interview you. The core of Ouroboros does not document git
  hosts or trackers
  ([How Ouroboros works](https://github.com/Q00/ouroboros/blob/main/docs/how-ouroboros-works.md)).
- **Strengths:** An ambiguity score blocks the code when the goal is not clear. A 3-stage evaluation:
  mechanical checks, semantic checks, and consensus of more than one model. Many agent runtimes. A browser
  console.
- **Limits:** No issue intake, pull request, or merge in the core documents. Team use is not documented.
  Native Windows is experimental
  ([Platform support](https://github.com/Q00/ouroboros/blob/main/docs/platform-support.md)).

### OctopusGarden

[OctopusGarden](https://github.com/foundatron/octopusgarden) builds software from a specification in Markdown
and scenarios in YAML. It generates code, builds it in Docker, and runs the scenarios against the container. An
LLM judge gives a score, and the failures go back to the generator until the score passes the threshold
([README](https://github.com/foundatron/octopusgarden#readme)).

- **How it differs:** The coding agent never sees the scenarios, so they are a holdout set. The design removes
  human code review. RossumWorks works on an existing repository, and a person approves a change that is not
  small or not low risk.
- **Strengths:** A test set that the agent cannot read. A score for each scenario step, not only pass or fail.
  A check of the specification before the run. A cheap model first, and a stronger model when the progress
  stops.
- **Limits:** No git host, pull request, or tracker in the README. It needs an Anthropic or OpenAI API key, and
  Docker. The last commit is from 2026-03-18, and the repository has 65 stars.

### AI-DLC

[AI-DLC](https://github.com/awslabs/aidlc-workflows) (AI-Driven Development Life Cycle) by AWS Labs is a set
of workflow rules and an engine for a coding agent. One core runs inside Claude Code, Kiro, Codex CLI, Cursor,
opencode, and GitHub Copilot ([README](https://github.com/awslabs/aidlc-workflows#readme)). You start it with
`/aidlc` and a request. It takes the work from the intent through requirements, design, code, and operation.

- **How it differs:** AI-DLC is interactive. It runs in a session of your coding agent, and it stops at
  approval gates for your decisions. RossumWorks runs unattended. It polls GitHub, and it asks you only for a
  change with risk
  ([Interaction modes](https://github.com/awslabs/aidlc-workflows/blob/main/docs/guide/07-interaction-modes.md)).
- **Strengths:** Many coding agents with one core. 11 workflow profiles, for example a bug fix or a proof of
  concept. Requirements and a design before the code. A state file and an audit trail in the repository, so
  teammates see the progress
  ([State and audit](https://github.com/awslabs/aidlc-workflows/blob/main/docs/guide/10-state-and-audit.md)).
  Team knowledge that the agents read. Windows support.
- **Limits:** A person must be in the session to answer the questions and the gates. The documents name no
  issue tracker and no merge policy. The method has many concepts to learn: spaces, intents, units, bolts, and
  33 stages.

### OpenAI Symphony

[Symphony](https://github.com/openai/symphony) is a specification of a service that polls an issue tracker,
makes a workspace for each issue, and runs a Codex session in it
([SPEC.md](https://github.com/openai/symphony/blob/main/SPEC.md)). The repository also has a prototype in
Elixir ([Elixir README](https://github.com/openai/symphony/blob/main/elixir/README.md)).

- **How it differs:** Symphony is the closest design to RossumWorks: the tracker holds the state, and there is
  no database. But Symphony runs only Codex, and the agent does the tracker updates through tools. RossumWorks
  runs only Claude, and the worker writes the status comment.
- **Strengths:** More trackers in the prototype: Linear, GitHub Issues, Jira Cloud, Asana, and GitLab. 10
  agents in parallel by default. The workflow is one file in the repository. You can write your own
  implementation from the specification.
- **Limits:** The README calls it "a low-key engineering preview for testing in trusted environments". The
  Elixir README calls the prototype "intended for evaluation only". OpenAI writes that it does not plan to
  maintain Symphony as a product ([announcement](https://openai.com/index/open-source-codex-orchestration-symphony/),
  2026-04-27). Symphony does not enforce quality gates. The last release is v0.0.3 on 2026-09-15.

### Machinist

[Machinist](https://github.com/owainlewis/machinist) is a job runner for coding agents. One control plane
holds the jobs. Runners on your machines ask it for work
([README](https://github.com/owainlewis/machinist#readme)).

- **How it differs:** Machinist has a central control plane with a database, for a whole team. RossumWorks
  has one worker for each person and no database. The default pipeline of Machinist has no separate review
  step. A cross-model review is an optional pipeline.
- **Strengths:** A merge gate with a risk level, and a merge rule in Go code, not in an agent. Runners on a
  Mac, a VM, Docker with gVisor, or Kubernetes. Many triggers: web app, API, MCP, schedule, GitHub labels,
  and Linear. A spend dashboard. A team board with sign-in.
- **Limits:** The README calls it "early-access". You operate a control plane and runners. A step cannot
  ask a person a question. Only an approval step stops a job.

### Open-Inspect

[Open-Inspect](https://github.com/open-inspect/background-agents) is a background agent system, inspired by
the Inspect agent of Ramp. The repository moved from `ColeMurray/background-agents`. It runs coding sessions
in cloud sandboxes, and you start them from the web, Slack, GitHub, or Linear
([README](https://github.com/open-inspect/background-agents#readme)).

- **How it differs:** Open-Inspect is a platform for interactive and background sessions, not a fixed issue
  workflow. It runs on cloud services that you deploy. RossumWorks runs on your computer.
- **Strengths:** A full development environment in each sandbox. Sessions that more than one person can share.
  Changes across up to 10 repositories in one session. Many entry points. Claude, Codex, and Grok models.
- **Limits:** It is single-tenant: all users must be trusted members of one organization. You must deploy
  Cloudflare and a sandbox provider. The documents do not describe fixed quality gates or an auto-merge
  policy. The repository has no releases.

### Open SWE (now Robin)

[Open SWE](https://github.com/langchain-ai/open-swe) by LangChain now has the name Robin. It investigates a
repository, implements a change in a sandbox, validates it, and delivers a pull request. It also reviews pull
requests and follows CI ([README](https://github.com/langchain-ai/open-swe#readme)). It runs on Deep Agents and
LangGraph.

- **How it differs:** Open SWE runs as a service for a team, in cloud sandboxes. RossumWorks runs on the
  computer of each person. Open SWE takes work from GitHub, Slack, and Linear. RossumWorks reads only GitHub
  issues.
- **Strengths:** Many entry points. A persistent sandbox for each thread. Reviews that learn the preferences
  of a repository. A human review in Slack, and a fast approval for small pull requests
  ([Human review in Slack](https://github.com/langchain-ai/open-swe/blob/main/docs/reference/human-review.md)).
  A model that you select ([Customization](https://github.com/langchain-ai/open-swe/blob/main/docs/CUSTOMIZATION.md)).
- **Limits:** The README says "Expect breaking changes and rough edges". The project does not accept issues or
  external contributions. The deployment as it is needs Managed Deep Agents of LangSmith. The approval
  prompts guard detected git pushes, "not every possible shell or API write". Local runs have no cloud sandbox
  isolation.

### Gas Town and Gas City

[Gas Town](https://github.com/gastownhall/gastown) by Steve Yegge is a workspace manager for many coding
agents. A coordinator agent, the Mayor, gives work to worker agents. A merge queue runs verification gates
and merges to the main branch ([README](https://github.com/gastownhall/gastown#readme)). The repository moved
from `steveyegge/gastown`.

[Gas City](https://github.com/gastownhall/gascity) is in the same GitHub organization. Its documents say that
Gas City is "the platform that machinery was extracted into", and that Gas Town is one orchestrator on it
([Coming from Gas Town?](https://docs.gascity.com/getting-started/coming-from-gastown)). Gas City, Inc. is the
steward of Gas City ([README](https://github.com/gastownhall/gascity#readme)). Thus this page gives the two
tools one row and one section.

- **How it differs:** Gas Town keeps work in its own tracker, Beads, not in GitHub issues. It is for many
  agents at the same time. RossumWorks is for a few issues for each person. Gas City lets you define your own
  roles and formulas. A formula such as `build-basic` plans, reviews, implements in parallel, and opens a pull
  request.
- **Strengths:** 20 to 30 agents, as stated. Persistent state in git worktrees and in the Beads ledger.
  Watchdog agents that find stuck agents. More than one agent runtime. A terminal feed and a web dashboard.
- **Limits:** Many new concepts to learn (Mayor, rigs, polecats, convoys, molecules). Many prerequisites: Go,
  Dolt, Beads, and tmux. In August 2026 the author wrote that "Gas Town effectively burned down" with Opus 4.7.
  The author also wrote: "only ever wound up using it to build itself"
  ([The shape of things to come](https://yegge.ai/essays/the-shape-of-things-to-come/)). The repository still
  gets commits, but the last release is v1.2.1 on 2026-06-06. Gas City gets releases (v1.5.1 on 2026-10-24),
  but it needs Dolt, Beads, and tmux too. Its README says that a new city can show partial status for some
  minutes after the start.

### SWE-AF

[SWE-AF](https://github.com/Agent-Field/SWE-AF) runs a team of agents on the AgentField control plane. One API
call with a goal and a repository starts the team. A planner splits the goal into issues, coders work in
parallel, and reviewers, QA, and a verifier check the result. The run ends with a draft pull request
([Architecture](https://github.com/Agent-Field/SWE-AF/blob/main/docs/ARCHITECTURE.md)).

- **How it differs:** SWE-AF starts from one goal and plans the issues itself. RossumWorks starts from issues
  that a person writes. SWE-AF has a fixed set of roles. RossumWorks has a configurable workflow.
- **Strengths:** A model for each role. More than one runtime and provider. Coders in separate git worktrees.
  Changes across more than one repository in one build. Three recovery loops: a retry, a new approach for the
  issue, and a new plan for the remaining issues
  ([README](https://github.com/Agent-Field/SWE-AF#readme)).
- **Limits:** The README calls it "public beta". It needs the AgentField control plane, and Python 3.12 or
  later. The documents do not describe human approval steps or a merge policy. The repository has no releases.

### Factory.ai

[Factory](https://docs.factory.com/) is a commercial product. Its agent is Droid. You use it in a desktop
app, a CLI, or a web app. Remote computers of Factory can run the work
([Delegations](https://docs.factory.com/docs/delegations)). The domain `factory.ai` now sends you to
`factory.com`.

- **How it differs:** Factory is a hosted product with paid seats. RossumWorks is a free tool that you run
  yourself. Factory takes work from chat and from trackers. RossumWorks takes work only from GitHub issues.
- **Strengths:** Many models of many vendors, and your own keys
  ([Models](https://docs.factory.com/docs/models)). Delegation from Slack, Linear, Jira, Teams, and Google
  Chat. Automations on a schedule, on GitHub events, or on webhooks
  ([Automations](https://docs.factory.com/docs/automations/overview)). Missions for large projects, with a plan
  that you approve ([Missions](https://docs.factory.com/docs/missions/overview)). Team plans with SSO, and
  on-premise options for Enterprise ([Pricing](https://factory.com/pricing)).
- **Limits:** The paid plans cost from $20 to $200 a month for each person
  ([Pricing](https://factory.com/pricing)). The documents state no open source license. A delegation starts
  with no approval step. The documents tell you to use branch protection to require a second reviewer
  ([Delegations](https://docs.factory.com/docs/delegations)).

## Where RossumWorks is strong, and where it is weak

### Strong

- **No server and no database.** GitHub holds the state, so after a restart the worker reads the state again
  from GitHub. Symphony has a similar design. All the other tools keep state of their own:
  - A database: Machinist, Zeroshot, Fabro, Ouroboros, Open-Inspect, Open SWE, SWE-AF, and OctopusGarden.
  - A ledger: Gas Town and Gas City, in Beads.
  - Files and a local Control Plane: Loki Mode.
  - A state file and an audit trail in the repository: AI-DLC.
  - The cloud of the vendor: Factory.
- **Gates in the default workflow.** Each change passes the build command, four reviews in new sessions, and a
  risk check. Machinist has a similar risk merge gate. Fabro and Zeroshot can do more, but you must design the
  graph.
- **A small installation.** One native program, plus `claude`, `git`, `tmux`, `jq`, `curl`, and a `gh` login
  ([README](../README.md)). Gas Town and Open-Inspect need more parts. Fabro is also one program, but its
  isolated sandboxes need Docker or Daytona.
- **A personal subscription.** The worker uses the unmodified `claude` CLI with your own login. Zeroshot,
  Machinist, Ouroboros, Gas Town, Gas City, and SWE-AF also can use your agent login.
- **Live mode, with the subscription only.** You can talk to the agent of an issue in a live conversation. The
  API key provider has no live mode ([Live mode](live-mode.md)). This is not unique: Fabro and Zeroshot let you
  steer a running agent, and Open-Inspect and Factory have interactive sessions.

### Weak

- **Claude only, and one model.** All sessions use the same model. Fabro, Zeroshot, Machinist, and SWE-AF can
  give a different model to each step or role, for example a review by a second vendor.
- **GitHub only.** RossumWorks does not read GitLab, Jira, or Linear. Symphony, Loki Mode, Zeroshot,
  Machinist, Open-Inspect, Open SWE, and Factory read more trackers or git hosts.
- **A machine must run the worker.** There is no hosted option. The documents do not recommend a cloud VM.
  Windows does not work. Fabro, Loki Mode, Zeroshot, Machinist, Open-Inspect, Open SWE, Gas City, and SWE-AF
  can run on a server, in Docker, or in the cloud. Factory and the zeroshot Platform are hosted services.
  AI-DLC supports Windows, and Ouroboros supports it as experimental.
- **Weaker isolation.** By default, the agent works in a git worktree on your machine, as your user. The
  isolation mode `container` runs each issue in a Docker container, with a filter of the network, on Linux only.
  It uses the kernel of the machine. Fabro, Loki Mode,
  Zeroshot, Machinist, Open-Inspect, Open SWE, Gas Town, and Gas City can run agents in containers, VMs, or
  cloud sandboxes. OctopusGarden builds and tests the code in Docker.
- **Small scale.** The default is two issues at the same time, and one repository for each factory. Gas Town
  states 20 to 30 agents. Symphony runs 10 by default. Open-Inspect and SWE-AF do changes across repositories.
- **No shared team view.** Each person sees only the issues of their own factory. Fabro, Machinist,
  Open-Inspect, Open SWE, and Factory have one shared web view for the team. The zeroshot Platform shares
  graphs. AI-DLC commits its state file, so teammates see the progress in the repository.
- **Young.** The first release is from 2026-11-15, the version is 0.x, and the repository has no stars on
  the research date.
- **A legal question.** The use of a Claude subscription from a script has a risk. An API key removes it, but
  it usually costs more ([Legal considerations](legal-considerations.md)).

## Other projects

These projects also give work to AI coding agents. This page gives only one fact for each, from its primary
source. It does not compare them.

| Project | Primary link | One fact |
|---|---|---|
| Fusion | <https://github.com/Runfusion/Fusion> | A board with columns from Planning to Done. Agents plan, build, review, and ship the tasks. MIT. |
| HAR | <https://github.com/os-factory/har> | A CLI and MCP server that runs each coding agent in its own worktree, with deterministic verify stages. Apache-2.0. |
| LoopForge | <https://github.com/Tencent/LoopForge> | A self-hosted workspace by Tencent. A LOOP is a workflow of agents, scripts, and human gates. MIT. |
| SuperPlane | <https://github.com/superplanehq/superplane> | Its description is "Open source factory for one-shot engineering", with a board of Backlog, Implement, Verify, and Done. Apache-2.0, with an Enterprise Edition folder. |
| Mastra Factory | <https://mastra.ai/factory> | An environment from Mastra that takes work from an issue to a reviewed pull request. It connects to GitHub, Linear, and Slack. No source repository is linked on the page. |
| ESF | <https://github.com/mitkox/esf> | A fork of Machinist that runs coding agents in CubeSandbox microVMs. Temporal coordinates the workflow. MIT. |
| Paperclip | <https://github.com/paperclipai/paperclip> | A Node.js server and React UI that manage a team of agents, with org charts, budgets, and cost tracking. MIT. |
| Super Simple Software Factory | <https://github.com/disler/super-simple-software-factory> | One skill that you copy into a repository. Python scripts own the workflow, and coding agents are steps in it. MIT. |

## Other lists of tools

These pages list or compare many tools. Other people maintain them, and this page does not check their
content.

- [Awesome Software Factories](https://github.com/varun1505/awesome-software-factories): a list on GitHub.
- [Software Factory Feature Matrix](https://tomrochette.com/agents/software-factory/software-factory-feature-matrix/):
  a feature matrix of 13 tools. Its tags say that AI generated it.
- [AI software factories: a survey of backlog-to-merged-code systems](https://arlabs.tech/research/software-factories-landscape):
  a survey by AR Labs, dated 2026-09-29.
- [Software Factory Directory](https://githits.com/software-factories/): a directory by GitHits.

## Sources

RossumWorks:

- [README](../README.md), [FAQ](faq.md), [Glossary](glossary.md), [Factory definition](factory-definition.md),
  [More than one factory](multiple-factories.md), [Providers](providers.md),
  [A worker on a cloud VM](cloud-worker.md), [Legal considerations](legal-considerations.md),
  [Live mode](live-mode.md), [Configuration](configuration.md)
- <https://github.com/MeterianHQ/rossumworks>

Fabro:

- <https://github.com/fabro-sh/fabro>
- <https://github.com/fabro-sh/fabro/blob/main/LICENSE.md>
- <https://github.com/fabro-sh/fabro/blob/main/docs/public/core-concepts/models.mdx>
- <https://github.com/fabro-sh/fabro/blob/main/docs/public/core-concepts/agents.mdx>
- <https://github.com/fabro-sh/fabro/blob/main/docs/public/administration/sandboxing.mdx>
- <https://github.com/fabro-sh/fabro/blob/main/docs/public/integrations/github.mdx>
- <https://docs.fabro.sh>

Loki Mode:

- <https://github.com/asklokesh/loki-mode>
- <https://github.com/asklokesh/loki-mode/blob/main/LICENSE>
- <https://www.autonomi.dev/>

Zeroshot:

- <https://github.com/the-open-engine/zeroshot>
- <https://github.com/the-open-engine/zeroshot/blob/main/docs/zeroshot-cli.md>
- <https://zeroshot.sh/>

Ouroboros:

- <https://github.com/Q00/ouroboros>
- <https://github.com/Q00/ouroboros/blob/main/docs/how-ouroboros-works.md>
- <https://github.com/Q00/ouroboros/blob/main/docs/platform-support.md>

OpenAI Symphony:

- <https://github.com/openai/symphony>
- <https://github.com/openai/symphony/blob/main/SPEC.md>
- <https://github.com/openai/symphony/blob/main/elixir/README.md>
- <https://openai.com/index/open-source-codex-orchestration-symphony/>

Machinist:

- <https://github.com/owainlewis/machinist>
- <https://machinist.sh>

Open-Inspect:

- <https://github.com/open-inspect/background-agents>
- <https://backgroundagents.dev>

OctopusGarden:

- <https://github.com/foundatron/octopusgarden>
- <https://github.com/foundatron/octopusgarden/blob/main/docs/architecture.md>

AI-DLC:

- <https://github.com/awslabs/aidlc-workflows>
- <https://github.com/awslabs/aidlc-workflows/blob/main/docs/guide/07-interaction-modes.md>
- <https://github.com/awslabs/aidlc-workflows/blob/main/docs/guide/10-state-and-audit.md>

Open SWE (now Robin):

- <https://github.com/langchain-ai/open-swe>
- <https://github.com/langchain-ai/open-swe/blob/main/docs/CUSTOMIZATION.md>
- <https://github.com/langchain-ai/open-swe/blob/main/docs/reference/human-review.md>
- <https://blog.langchain.com/open-swe-an-open-source-framework-for-internal-coding-agents/>

Gas Town and Gas City:

- <https://github.com/gastownhall/gastown>
- <https://yegge.ai/essays/the-shape-of-things-to-come/>
- <https://github.com/gastownhall/gascity>
- <https://docs.gascity.com/getting-started/coming-from-gastown>

SWE-AF:

- <https://github.com/Agent-Field/SWE-AF>
- <https://github.com/Agent-Field/SWE-AF/blob/main/docs/ARCHITECTURE.md>

Factory.ai:

- <https://docs.factory.com/>
- <https://docs.factory.com/docs/models>
- <https://docs.factory.com/docs/automations/overview>
- <https://docs.factory.com/docs/delegations>
- <https://docs.factory.com/docs/missions/overview>
- <https://factory.com/pricing>

Other projects and other lists of tools: the links in the two sections above.
