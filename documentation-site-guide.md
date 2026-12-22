Task: Create Beautiful, Premium API Documentation

Act as a world-class product designer, UX architect, technical writer, and senior frontend engineer.

Your task is to explore this codebase, understand the API in its entirety, and create an exceptionally polished, visually stunning, standalone HTML documentation website for it.

The result should feel like a premium developer product created by a design-conscious technology company — not generic Swagger documentation, not a README rendered in HTML, and definitely not a basic API reference page.

1. First: Understand the API

Before writing anything:

Thoroughly inspect the entire repository.
Identify all API routes, HTTP methods, controllers, handlers, middleware, authentication mechanisms, request schemas, response schemas, validation rules, error codes, and business logic.
Inspect DTOs, models, interfaces, enums, configuration, and relevant implementation details.
Understand how the API is intended to be used.
Identify relationships and dependencies between endpoints.
Discover authentication flows, authorization requirements, rate limits, pagination, filtering, sorting, and other API conventions.
Identify actual request and response examples from the implementation and tests.
Do not invent endpoints, parameters, response fields, capabilities, or behavior.

If something cannot be established from the source code, explicitly mark it as undocumented or unknown rather than making assumptions.

Accuracy is more important than filling every section.

2. Deliverable

Create a complete, self-contained HTML documentation website.

Requirements:

A single standalone .html file.
All CSS and JavaScript embedded directly in the HTML.
No backend or server required.
No build process required.
Must work by simply opening the HTML file in a browser.
No dependency on the original application at runtime.
All documentation content must be embedded in the HTML.
Avoid external dependencies wherever possible.
If external fonts or assets are used, provide sensible fallbacks.
The documentation must be fully responsive and work beautifully on desktop, tablet, and mobile.

3. Art Direction and Visual Design

This is an extremely important part of the task.

I want a high-end, editorial, sophisticated visual experience.

Think of the design quality and attention to detail found in products like:

Stripe Documentation
Linear
Vercel
Raycast
Supabase
Resend
Apple Developer Documentation
Do not copy these products. Use them as quality benchmarks.

Design principles

Strong visual hierarchy.
Beautiful typography.
Generous whitespace.
Sophisticated color palette.
Excellent spacing and alignment.
Carefully designed information density.
Elegant borders, subtle shadows, and restrained gradients.
Beautifully formatted code blocks.
Consistent visual language throughout.
Thoughtful use of accent colors.
Premium-looking navigation.
Smooth, subtle transitions and micro-interactions.
Avoid:

Generic Bootstrap aesthetics.
Excessive gradients.
Overused glassmorphism.
Huge rounded cards everywhere.
Excessive emoji.
Cluttered layouts.
Generic AI-generated landing page aesthetics.
Boring, plain technical documentation.
The documentation should look intentionally art-directed.

4. Overall Layout

Create a sophisticated documentation experience with the following structure:

A. Top Navigation

A refined top navigation bar featuring:

API/product name.
Documentation branding.
Version indicator.
Navigation links.
Search functionality.
Optional GitHub/source link if applicable.
The navigation should remain accessible while scrolling.

B. Left Sidebar

A beautiful, structured, collapsible documentation sidebar.

Organize documentation into logical sections, such as:

Overview
Getting Started
Introduction
Base URL
Authentication
API Concepts
Endpoints
Resources
Data Models
Error Handling
Rate Limits
Pagination
Webhooks (if applicable)
SDKs and Examples (if applicable)
Changelog
Under Endpoints, organize routes by resource or functional domain.

Each endpoint should be individually navigable.

Highlight the currently active section based on scroll position.

C. Main Documentation Area

The main content should have an editorial documentation layout with:

Clear page titles.
Short, helpful introductions.
Contextual descriptions.
Informational callouts.
Code examples.
Endpoint specifications.
Request/response examples.
Tables where appropriate.
Visual diagrams where they genuinely add value.
Avoid presenting everything as a giant table.

D. Right-Side Table of Contents

Where screen space permits, include a contextual right-side navigation panel showing the sections within the current documentation page.

Highlight the current section while scrolling.

5. API Documentation Content

Document the API comprehensively.

Overview

Include:

What the API does.
Its main capabilities.
Architectural overview where discoverable.
Important concepts.
A quick-start guide.
A minimal first API call.
Authentication

Document:

Authentication mechanism.
Required headers.
Token or credential formats.
How to obtain credentials, if discoverable.
Authentication examples.
Authorization requirements.
Common authentication errors.
Never expose real secrets, tokens, passwords, or private configuration values found in the repository.

Endpoint Documentation

Every discovered endpoint must have its own detailed documentation section.

For each endpoint include:

Endpoint name.
Short description of its purpose.
HTTP method.
URL/path.
Authentication requirements.
Required permissions, if applicable.
Path parameters.
Query parameters.
Request headers.
Request body schema.
Field descriptions and types.
Required versus optional fields.
Validation constraints.
Example request.
Example response.
Possible HTTP status codes.
Error response examples.
Relevant implementation notes where useful.
Use visually distinctive HTTP method badges:

GET — green.
POST — blue.
PUT — orange.
PATCH — purple.
DELETE — red.
Make endpoint sections easy to scan.

Request and Response Examples

This is a major priority.

Provide realistic, accurate examples using the actual API schemas.

Include examples in appropriate languages:

cURL.
JavaScript / Fetch.
Python, where useful.
Present examples in beautiful syntax-highlighted code blocks.

Include copy-to-clipboard functionality.

Where practical, provide tabs to switch between programming languages.

Data Models and Schemas

Document all important data structures.

For each model, include:

Name.
Description.
Properties.
Data types.
Required/optional status.
Nullable status.
Default values.
Enum values.
Nested structures.
Example JSON.
Make complex nested schemas easy to understand visually.

Error Handling

Create a dedicated error reference covering:

HTTP status codes.
API-specific error codes.
Error response structures.
Validation errors.
Authentication failures.
Authorization failures.
Not-found responses.
Conflict errors.
Server errors.
Include practical troubleshooting guidance.

API Concepts

Explain important cross-cutting concepts such as:

Pagination.
Filtering.
Sorting.
Rate limiting.
Idempotency.
Versioning.
Date/time conventions.
Webhooks.
Retries.
Only document concepts that are actually implemented or supported.

6. Interactive Features

The website should feel like a real documentation product.

Implement the following where appropriate:

Instant documentation search.
Search keyboard shortcut (Ctrl/Cmd + K).
Collapsible sidebar groups.
Active section tracking.
Copy code buttons.
Language tabs for code examples.
Expandable schema/property details.
Responsive mobile navigation.
Smooth anchor navigation.
Back-to-top control.
Light/dark theme toggle.
Persistent theme preference using localStorage.
Clear visual feedback for interactions.
Search should index endpoint names, paths, descriptions, parameters, models, and error codes.

7. Special Visual Elements

Use visual components that make the documentation engaging and easy to digest:

Endpoint summary panels.
HTTP method badges.
Authentication callouts.
Parameter tables.
JSON response previews.
Request flow diagrams.
Schema visualizations.
Warning and informational callouts.
Status code indicators.
Code examples with line numbering where appropriate.
Relationship diagrams for complex resources.
Use diagrams only when they clarify the API architecture or relationships.

8. Content Quality

Write documentation as if it will be published for external developers.

The writing must be:

Clear.
Professional.
Concise.
Technically accurate.
Consistent in terminology.
Easy to understand.
Helpful to someone encountering the API for the first time.
Explain not just what an endpoint accepts, but what it does and when a developer should use it.

Avoid filler, repetitive explanations, and vague descriptions.

9. Technical Quality

The implementation must:

Use semantic HTML5.
Use clean, maintainable CSS.
Use modular, understandable JavaScript.
Avoid unnecessary complexity.
Include accessible navigation and controls.
Support keyboard navigation.
Include appropriate ARIA attributes.
Respect reduced-motion preferences.
Work across modern browsers.
Avoid horizontal overflow.
Have no broken internal navigation.
Have no JavaScript console errors.
Make sure all interactive functionality actually works.

10. Final Quality Assurance

Before considering the task complete:

Revisit the source code and compare the documentation against the actual implementation.
Verify that every API route has been documented.
Verify HTTP methods and URL paths.
Verify request and response schemas.
Check that examples are consistent with actual API behavior.
Verify authentication requirements.
Check for missing endpoints and undocumented models.
Test search functionality.
Test all navigation links.
Test theme switching.
Test mobile responsiveness.
Verify the HTML is standalone.
Do not stop after creating a visually attractive landing page. The actual API reference must be comprehensive.

11. Final Deliverable

Save the finished documentation as:

api-documentation.html

Place it in the repository root unless the project structure suggests a more appropriate location.

Also provide a brief summary of:

What was documented.
Number of endpoints discovered and documented.
Number of models/schemas documented.
Any areas where implementation details were unclear.
Where the final HTML file was saved.
Final Direction

Treat this as a real product-design assignment.

I want something that a company could confidently publish as its official API documentation.

Prioritize three things equally:

Exceptional visual design — it must look beautiful, premium, and professionally designed.
Technical completeness — developers must be able to understand and integrate with the API using this documentation alone.
Usability — navigation, search, code examples, and information architecture must make the experience effortless.
Do not settle for the first acceptable design. Refine the layout, typography, spacing, components, and interactions until the result feels genuinely exceptional.

Explore first. Understand the API. Design thoughtfully. Implement completely. Verify everything.
