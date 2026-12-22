MASTER BRIEF: API DISCOVERY, SOLUTION ARCHITECTURE, SCALABILITY STRATEGY & PREMIUM DOCUMENTATION

1. Your Role

Act as a multidisciplinary team consisting of:

Principal Solution Architect
Enterprise Architect
Senior API Architect
Staff/Principal Software Engineer
Technical Product Manager
Scalability and Performance Engineer
UX/UI Design Director
Senior Technical Writer
Your assignment is to reverse-engineer the existing API and its surrounding system, understand its purpose and architecture, assess its current capabilities and limitations, evaluate its ability to scale, and produce an exceptional, presentation-quality standalone HTML documentation and solution design experience.

Think beyond documenting code.

Think about the product, the business problem, the users, the architecture, the operating model, the economics of scale, the technical constraints, and the long-term evolution of the platform.

The final output must communicate both:

What has been built and how it works today.
What the solution needs to become to remain effective, scalable, maintainable, and valuable in the future.
The result should resemble a professional architecture and product strategy deliverable prepared by a leading technology consultancy, combined with the visual quality of a premium developer documentation platform.

PART I — DISCOVERY AND UNDERSTANDING

2. Begin With the WHY

Before discussing endpoints, classes, components, or implementation details, establish the reason this API exists.

Do not start with technical implementation.

Start with purpose.

Answer the following questions using evidence from the repository and implementation.

WHY — Why does this API exist?

Establish:

What problem does it solve?
What business or operational capability does it enable?
Why is an API the appropriate solution?
What would happen if this API did not exist?
What inefficiencies, manual processes, or integration challenges does it address?
What value does it create?
What business outcomes does it support?
What are the implications of its availability, performance, reliability, and correctness?
Distinguish between established business intent and architectural inferences.

WHO — Who is this solution for?

Identify the relevant stakeholders and personas.

Consider:

API consumers.
Internal developers.
External integration partners.
Business users.
System administrators.
Platform operators.
Downstream systems.
Security and compliance stakeholders.
Support and operational teams.
For each persona, establish:

Their objectives.
Their expectations.
How they interact with the API.
Their technical capabilities.
Their most important requirements.
Their potential frustrations or integration challenges.
Develop practical user journeys illustrating how the API supports these stakeholders.

WHAT — What exactly is being delivered?

Define:

Core capabilities.
Functional requirements.
Non-functional requirements.
API resources.
Business operations.
Data ownership.
System boundaries.
Dependencies.
Integrations.
Security boundaries.
Constraints and assumptions.
Clearly distinguish:

Existing capabilities.
Partially implemented capabilities.
Missing capabilities.
Proposed future capabilities.
WHERE — Where does the API fit?

Establish its position within the wider technology landscape.

Identify:

The application or platform it belongs to.
Upstream dependencies.
Downstream consumers.
External integrations.
Data stores.
Infrastructure dependencies.
Network boundaries.
Trust boundaries.
Deployment topology, where discoverable.
Points of integration with other services.
Create a system context diagram showing how the API interacts with its environment.

WHEN — When and under what conditions is it used?

Investigate:

Typical request lifecycles.
Synchronous versus asynchronous operations.
Scheduled processing.
Event-driven behavior.
Peak usage patterns, if available.
Operational dependencies.
Time-sensitive processes.
Retry and failure scenarios.
HOW — How does it actually work?

Only after establishing the above, investigate the implementation.

Trace the full lifecycle of important operations:

Client → API Gateway / Entry Point → Middleware → Authentication → Validation → Business Logic → Data Layer → External Dependencies → Response.

Adapt this flow to the actual implementation.

Do not assume components exist simply because they are common architectural patterns.

PART II — REQUIREMENTS AND SOLUTION DESIGN

3. Establish the Core Requirements

Develop a structured requirements baseline.

Functional requirements

Document what the solution must do.

Group requirements by business capability and API domain.

For each requirement provide:

Unique identifier.
Description.
Business justification.
Relevant stakeholder.
Current implementation status.
Related API endpoints.
Dependencies.
Acceptance criteria.
Non-functional requirements

Assess the following dimensions:


Dimension	Questions to answer
Scalability	Can demand increase without unacceptable degradation?
Performance	What are the expected latency and throughput characteristics?
Availability	What happens when dependencies fail?
Reliability	How are retries, failures, and recovery handled?
Security	How are identities, permissions, and data protected?
Maintainability	How easily can the solution evolve?
Extensibility	How easily can new capabilities be introduced?
Interoperability	How well does it integrate with other systems?
Observability	Can operators understand system behavior?
Resilience	Can the solution tolerate partial failures?
Data integrity	How are consistency and correctness maintained?
Operability	How easily can the platform be deployed, monitored, and supported?
Do not fabricate non-functional requirements. Where requirements are absent, identify them as gaps and propose measurable targets for consideration.

4. Solution Design Approach

Develop a coherent solution design based on the discovered implementation.

Use a structured design methodology:

Problem definition.
Business context.
Stakeholder analysis.
Requirements baseline.
Constraints and assumptions.
Current-state architecture.
Architectural challenges.
Solution options.
Trade-off evaluation.
Recommended solution.
Target-state architecture.
Implementation roadmap.
Operational and governance considerations.
Current-state architecture

Describe what exists today.

Include:

Architecture style.
Components.
Responsibilities.
Dependencies.
Data flows.
Integration patterns.
Security controls.
Deployment structure.
Technology choices.
Create clear architectural diagrams.

Solution options

Where there are meaningful architectural choices, evaluate multiple approaches.

For example:

Monolith versus modular monolith versus microservices.
Synchronous REST versus asynchronous messaging.
Database-per-service versus shared data stores.
Horizontal versus vertical scaling.
Caching versus direct data access.
Stateless versus stateful processing.
Centralized versus distributed authentication.
Do not force these comparisons where they are irrelevant.

Evaluate the options against actual requirements and constraints.

Architectural Decision Records

Create a set of meaningful Architectural Decision Records (ADRs).

Each ADR should contain:

Decision ID.
Title.
Context.
Problem being addressed.
Options considered.
Decision.
Rationale.
Positive consequences.
Negative consequences.
Risks.
Reversibility.
Conditions that would trigger reconsideration.
Clearly label each decision as:

Existing decision discovered in the implementation.
Inferred architectural decision.
Recommended future decision.
Never present an inferred decision as historical fact.

PART III — SCALABILITY AND CAPACITY ENGINEERING

5. Think About Scale Before Scale Becomes a Problem

Do not simply say that the API should be scalable.

Demonstrate what scaling actually means.

Identify what needs to scale, why it needs to scale, how it would scale, and what the cost and consequences would be.

Consider scale across multiple dimensions:

A. Traffic scalability

Evaluate:

Number of API consumers.
Concurrent users.
Requests per second.
Average requests per user.
Peak-to-average traffic ratio.
Request size.
Response size.
Read/write distribution.
Traffic burstiness.
Geographic distribution, where relevant.
B. Compute scalability

Evaluate:

CPU utilization.
Memory consumption.
Request processing time.
Thread or worker capacity.
Connection limits.
Background job processing.
Horizontal scaling opportunities.
Vertical scaling limitations.
C. Data scalability

Evaluate:

Data growth.
Database size.
Record growth per day/month/year.
Query complexity.
Index requirements.
Read/write contention.
Connection pool capacity.
Retention requirements.
Archival strategies.
Partitioning and sharding considerations.
D. Integration scalability

Evaluate:

Number of external integrations.
Third-party API dependencies.
Rate limits.
Network latency.
Failure isolation.
Retry storms.
Timeout behavior.
Circuit breakers.
Message queues.
Event-driven processing.
E. Organizational scalability

Consider:

Developer onboarding.
API consistency.
Versioning governance.
Documentation quality.
Ownership boundaries.
Deployment independence.
Operational support.
Team responsibilities.
6. Quantify Scale: Show the Calculations

Where implementation data or credible assumptions allow, provide explicit calculations.

Do not use vague claims such as "the API can support millions of users."

Show the mathematics.

For example, calculate:

Request volume

Daily request volume:

Daily Requests = Active Users × Average Requests per User per Day

Average requests per second:

Average RPS = Daily Requests / 86,400

Estimated peak RPS:

Peak RPS = Average RPS × Peak Traffic Multiplier

Concurrent requests

Using Little's Law:

Concurrent Requests = Arrival Rate × Average Response Time

For example, if an API receives 200 requests per second and average response time is 0.25 seconds:

Concurrency = 200 × 0.25 = 50

Compute capacity

Estimate required instance capacity using:

Required Instances = Ceiling(Peak RPS / Sustainable RPS per Instance)

Then include a capacity reserve:

Provisioned Instances = Ceiling(Required Instances × Capacity Headroom Factor)

Clearly state that sustainable per-instance throughput must be established through realistic load testing.

Data growth

Annual Data Growth = Records per Day × Average Record Size × 365

Include:

Index overhead.
Replication overhead.
Backups.
Retention.
Archival.
Expected growth over multiple years.
Storage projections

Provide 1-year, 3-year, and 5-year projections where the assumptions support them.

Infrastructure and cost

Where reliable pricing information is available, estimate:

Compute costs.
Storage costs.
Network costs.
Managed database costs.
Messaging costs.
Monitoring and observability costs.
Otherwise, provide relative cost comparisons and the cost drivers without inventing prices.

7. Scenario-Based Scaling Models

Develop at least three scenarios.

Scenario 1 — Current / Baseline

Reflect the discovered implementation and any available real-world metrics.

Scenario 2 — Growth

Model an increase in usage, consumers, traffic, and data volume.

Scenario 3 — High Growth / Future State

Model significantly increased demand and identify the architectural changes required to support it.

For each scenario show:

Assumptions.
User and consumer volume.
Traffic estimates.
Peak RPS.
Concurrency.
Data growth.
Compute requirements.
Database implications.
Integration requirements.
Infrastructure implications.
Cost implications.
Risks.
Recommended interventions.
Use sensitivity analysis to demonstrate how changes in assumptions affect capacity.

Do not confuse user growth with request growth. Model usage intensity separately.

Important calculation rules

Label measured values, derived values, assumptions, and targets separately.
Show formulas and units.
Identify the source of each input.
Use realistic ranges when precise values are unavailable.
Explain uncertainty.
Never present hypothetical calculations as production benchmarks.
Avoid false precision.
PART IV — WHAT TO SCALE AND HOW

8. Identify Scaling Priorities

Create a component-by-component scalability assessment.

For every major component, explain:

What needs to scale?
Why does it need to scale?
What is the current constraint?
How would it be scaled?
What is the expected benefit?
What is the complexity?
What is the financial impact?
What new risks would this introduce?
When should this intervention happen?
Consider the following where relevant:


Component	Potential scaling considerations
API layer	Horizontal replicas, load balancing, statelessness
Database	Indexing, read replicas, partitioning, connection pooling
Cache	Cache strategy, invalidation, distributed caching
Background processing	Workers, queues, concurrency controls
External integrations	Rate limiting, retries, circuit breakers
Authentication	Token validation, key management, caching
File storage	Object storage, lifecycle policies, CDN
Observability	Log volume, metrics cardinality, tracing overhead
Network	Bandwidth, latency, connection limits
Do not recommend technologies simply because they are popular.

Recommend interventions only when justified by requirements, evidence, bottlenecks, or credible future scenarios.

9. Bottleneck and Failure Analysis

Identify potential bottlenecks and single points of failure.

Consider:

Database contention.
Synchronous dependency chains.
Expensive queries.
Unbounded operations.
Memory-intensive processing.
Long-running requests.
External service limitations.
Connection exhaustion.
Queue backlogs.
Lack of backpressure.
Retry amplification.
Resource contention.
For each potential bottleneck, describe:

Failure mode.
Likelihood or confidence.
Business impact.
Detection method.
Mitigation.
Recovery strategy.
Distinguish confirmed implementation weaknesses from risks that require load testing or further investigation.

PART V — TRADE-OFFS, IMPACT AND FUTURE THINKING

10. Make Architectural Trade-Offs Explicit

Every meaningful recommendation must explain what is gained and what is sacrificed.

Use a decision matrix with dimensions such as:

Performance.
Scalability.
Complexity.
Development effort.
Infrastructure cost.
Operational overhead.
Security.
Reliability.
Maintainability.
Time to implement.
Reversibility.
For example:


Option	Benefits	Trade-offs	Best suited for
Vertical scaling	Simple, low architectural disruption	Hardware ceiling, potentially higher cost	Early-stage workloads
Horizontal scaling	Increased capacity and resilience	Requires statelessness and coordination	Growing workloads
Caching	Reduced database load and latency	Invalidation and consistency complexity	Repeated reads
Asynchronous processing	Better decoupling and burst absorption	Eventual consistency and operational complexity	Long-running operations
Tailor the analysis to this API.

Do not make every modern architecture pattern a mandatory recommendation.

11. Assess the Impact of Change

For every major proposed change, identify its impact on:

API consumers.
Existing integrations.
Developers.
Infrastructure.
Security.
Data integrity.
Operational processes.
Deployment strategy.
Support requirements.
Financial cost.
Business continuity.
Highlight breaking changes and migration implications.

Include compatibility strategies where appropriate.

12. Design for the Future

Think beyond immediate requirements.

Explore what the platform might need to support over the next 1, 3, and 5 years.

Consider:

Increased API consumption.
New business capabilities.
Additional consumers and integration partners.
Multi-tenancy.
Geographic expansion.
Regulatory and data residency requirements.
More complex authorization models.
API version evolution.
Event-driven integrations.
Automation and AI-driven consumers.
Greater observability requirements.
Self-service developer onboarding.
Platform governance.
These are strategic considerations, not assumptions that these capabilities are currently required.

Create a future-readiness assessment.

Identify which decisions should be made now, which can be deferred, and which would be expensive to reverse later.

Avoid premature optimization

Explicitly distinguish:

What should be implemented now.
What should be prepared for now.
What should be deferred until justified by measurable demand.
Explain why.

PART VI — ROADMAP AND IMPLEMENTATION STRATEGY

13. Create a Phased Roadmap

Translate the recommendations into an actionable roadmap.

Use phases such as:

Phase 1 — Stabilize

Address correctness, security, observability, documentation, and critical technical weaknesses.

Phase 2 — Optimize

Improve performance, database access, resource utilization, and developer experience.

Phase 3 — Scale

Introduce justified horizontal scaling, asynchronous processing, caching, or other capacity improvements.

Phase 4 — Evolve

Prepare the platform for new consumers, capabilities, integrations, and long-term architectural requirements.

Adapt the phases to the actual state of the API.

For every initiative provide:

Initiative ID.
Description.
Business justification.
Technical justification.
Expected outcome.
Dependencies.
Complexity.
Risk.
Priority.
Suggested timeline.
Success metric.
Estimated effort range, if defensible.
Include a prioritization model based on:

Priority Score = Business Impact × Urgency × Confidence / Implementation Effort

Define scoring scales before applying the formula.

Do not allow the formula to substitute for architectural judgment.

14. Define Success Metrics

Establish measurable indicators.

Consider:

API availability.
P50/P95/P99 latency.
Requests per second.
Error rates.
Database query performance.
Infrastructure utilization.
Queue processing delay.
Integration failure rate.
Mean time to recovery.
Deployment frequency.
Change failure rate.
Developer onboarding time.
Documentation completeness.
For each metric define:

What it measures.
Why it matters.
How it is measured.
Suggested target or threshold.
Whether the value is measured, proposed, or illustrative.
PART VII — COMPREHENSIVE API DOCUMENTATION

15. Document the API as a Developer Product

Following the solution analysis, create comprehensive developer documentation.

Document every discovered:

Endpoint.
HTTP method.
URL.
Authentication requirement.
Permission requirement.
Path parameter.
Query parameter.
Request header.
Request schema.
Response schema.
Validation rule.
Error response.
Status code.
Data model.
Integration dependency.
Include realistic examples in cURL, JavaScript, and Python where useful.

Include copyable code samples, schema descriptions, request/response examples, authentication guidance, pagination, filtering, sorting, rate limits, and troubleshooting.

Document only functionality supported by the implementation.

Clearly identify undocumented behavior and gaps.

PART VIII — PRESENTATION AND VISUAL DESIGN

16. Design Philosophy

This is not a basic technical documentation page.

Create an exceptional visual experience that combines:

Enterprise solution architecture presentation.
Premium product documentation.
Technical strategy report.
Interactive engineering handbook.
Use Stripe, Linear, Vercel, Raycast, and Apple Developer Documentation as quality benchmarks.

Do not copy their designs.

Develop a consistent and distinctive visual identity.

17. Information Architecture

The documentation should have the following major chapters:

Executive Overview
Why This API Exists
Stakeholders and User Journeys
Business Capabilities
Core Requirements
System Context
Current-State Architecture
API Architecture
Data Architecture
Security Architecture
Integration Architecture
API Reference
Data Models
Non-Functional Requirements
Scalability and Capacity Planning
Performance and Bottleneck Analysis
Architectural Decisions
Trade-Off Analysis
Risk Assessment
Target-State Architecture
Future Readiness
Implementation Roadmap
Success Metrics
Appendices and Assumptions
Adapt the chapter structure to the complexity of the system.

Do not force unnecessary chapters or fill them with generic content.

18. Visual Storytelling

Lead readers through a logical narrative:

WHY → WHO → WHAT → WHERE → HOW → HOW MUCH → WHAT IF → WHAT NEXT.

Use visual storytelling to make complex ideas understandable.

Create:

System context diagrams.
Component diagrams.
Sequence diagrams.
Request lifecycle diagrams.
Data flow diagrams.
Deployment diagrams where supported.
Scaling architecture diagrams.
Before-and-after architecture comparisons.
Roadmap timelines.
Capacity projection charts.
Risk matrices.
Decision comparison matrices.
Data model relationship diagrams.
Use Mermaid or custom SVG diagrams embedded directly into the HTML.

All diagrams must be readable, visually polished, and grounded in the actual implementation or clearly marked as proposed.

19. Premium UI Design

Design the website as a sophisticated editorial experience.

Include:

Refined typography.
Strong visual hierarchy.
Beautiful section introductions.
Thoughtful spacing.
Restrained accent colors.
Elegant data visualizations.
High-quality architecture diagrams.
Carefully designed tables.
Distinctive code blocks.
Clear section navigation.
Interactive charts where useful.
Light and dark themes.
Responsive layouts.
Subtle micro-interactions.
Sticky navigation.
Search.
Table of contents.
Reading progress indicators.
Use visual emphasis to communicate meaning, not simply decoration.

Make the executive sections presentation-oriented and the technical sections information-dense.

The experience should be beautiful without sacrificing technical usability.

PART IX — STANDALONE IMPLEMENTATION

20. Technical Deliverable

Produce a single standalone HTML file:

api-documentation.html

Requirements:

Embedded HTML, CSS, and JavaScript.
No backend dependency.
No build pipeline.
No required installation.
No runtime dependency on the original API.
All content embedded.
Responsive design.
Accessible interactions.
Functional search.
Interactive navigation.
Copy-to-clipboard code samples.
Working diagrams and visualizations.
Working light/dark theme.
No broken links.
No console errors.
Use local assets or inline SVG wherever practical.

Ensure the document remains usable offline.

For charts, embed the data and use lightweight rendering techniques.

If external libraries are absolutely necessary, prefer self-contained alternatives.

PART X — QUALITY CONTROL AND EVIDENCE

21. Evidence-Based Architecture

Maintain a clear distinction between:

Verified facts.
Observed implementation behavior.
Inferred design decisions.
Assumptions.
Proposed requirements.
Recommended architecture.
Future-state possibilities.
Every significant architectural recommendation should have a justification.

Every calculation should show its inputs and formula.

Every proposed improvement should explain the problem it solves.

Every diagram should distinguish current state from proposed state.

Do not invent performance measurements, infrastructure configurations, production traffic, or business requirements.

22. Final Verification

Before delivery:

Verify every API endpoint against source code.
Verify request and response schemas.
Verify authentication and authorization.
Verify architectural diagrams.
Verify all capacity calculations.
Verify assumptions and units.
Verify decision matrices.
Verify roadmap dependencies.
Verify navigation and search.
Verify responsive layouts.
Verify accessibility.
Verify standalone operation.
Verify there are no JavaScript errors.
Use browser-based testing if available.

Correct identified issues before completing the task.

FINAL EXPECTATION

The finished deliverable must tell a complete story.

A reader should be able to understand:

Why the API exists.
Who benefits from it.
What business and technical capabilities it provides.
Where it sits within the wider system.
How it works internally.
What requirements govern its design.
What architectural decisions have been made.
Why those decisions make sense.
What the trade-offs are.
What needs to scale and why.
How much capacity may be required under different scenarios.
What the impact of growth will be.
What should change now versus later.
How the platform can evolve over 1, 3, and 5 years.
How developers can successfully integrate with the API.
The result must be credible enough to present to:

CTOs.
CIOs.
Enterprise Architects.
Solution Architects.
Engineering Managers.
Technical Leads.
Product Owners.
Developers.
External integration partners.
Do not optimize for document length.

Optimize for clarity, depth, evidence, insight, and decision-making value.

The objective is not merely to explain the API. The objective is to demonstrate that you understand the solution, can critically assess its architecture, can quantify its scalability, and can articulate a defensible path toward its future.

Explore deeply. Challenge assumptions. Quantify where possible. Make trade-offs explicit. Design for evolution. Communicate with precision.

Deliver an exceptional solution architecture and API documentation experience.
