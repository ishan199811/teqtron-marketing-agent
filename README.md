# Teqtron Marketing Agent (Pilot v1.0)

AI-assisted B2B marketing platform built strictly to **Teqtron Marketing Agent: Design and Pilot Plan (v1.0)**.

## Architecture & Core Rules
- **Multi-Agent Pipeline (Claude API):**
  - **Orchestrator** (`OrchestratorService`): Runs daily at `06:00`, enforces Section 5 rules, schedules Day-4/Day-8 follow-ups into the approval queue, and triggers weekly LinkedIn posts.
  - **Prospector** (`ProspectorAgentService`): Uses Apollo search + Claude Web Search + HubSpot read ONLY. Scores Fit (0–40) + Intent (0–35) + Timing (0–25), deduplicates, and filters DNC / EU-UK.
  - **Researcher** (`ResearcherAgentService`): Runs ONLY for accounts scoring `>= 70`. Uses Claude strong model + Web Fetch + Apollo enrich + Knowledge Base to write a One-Page Brief and pick 2–3 US/Canada contacts.
  - **Writer** (`WriterAgentService`): Uses Claude fast model + packaged Teqtron Skills (`src/main/resources/skills/`) + Knowledge Base + Memory ONLY. Drafts 3-touch email sequences, LinkedIn notes (`< 300` chars), and weekly LinkedIn posts, flagging any unverified claims.
  - **Weekly Learning Loop** (`WeeklyLearningService`): Summarizes approval rates, light edits, rejection reasons, and replies every Friday at `08:00` and proposes scoring/prompt improvements for human acceptance.
- **Non-Negotiable Safety & Compliance:**
  - **Model has NO send tool.** Only the backend `GmailSenderService` dispatches approved emails.
  - **Dry-Run Mode** defaults to `true` (`TEQTRON_PILOT_DRY_RUN=true`) for the 20-account pilot dry run.
  - **GDPR Pilot Scope:** US and Canada contacts only; EU/UK contacts are excluded automatically.
  - **CAN-SPAM:** Every outgoing email includes named sender, physical postal address, and a working `/api/v1/unsubscribe/{token}` opt-out endpoint that updates local DNC + HubSpot and cancels follow-ups.
  - **No LinkedIn Scraping / Automation:** LinkedIn notes and posts are copied and sent/published by hand.

## Quick Start
1. Copy `.env.example` and configure your environment variables (`DB_*`, `ANTHROPIC_API_KEY`, `APOLLO_API_KEY`, `HUBSPOT_SERVICE_KEY`, `GMAIL_*`, and optional `APOLLO_MCP_URL` / `HUBSPOT_MCP_URL`).
2. Start the Spring Boot app (`server.port=8080`).
3. Open the **Approval Desk UI** at `http://localhost:8080/` (Swagger UI at `http://localhost:8080/swagger-ui.html`).
4. Sign in with a named pilot reviewer account (default dev passwords in `application.properties`, override via `TEQTRON_ADMIN_PASSWORD` / `TEQTRON_REVIEWER_PASSWORD`):
   - `darshan` (Admin / Practice Lead)
   - `edi-lead`, `plm-lead`, `integration-lead`, `ai-lead` (Practice Lead reviewers)
5. Click **Load Demo Data** in the top bar (or `POST /api/v1/pilot/seed-demo`) to preview the illustrative pilot accounts and drafts across all 5 screens (`Approval queue`, `Accounts`, `Post drafts`, `Knowledge & ICPs`, `Pilot results`).
