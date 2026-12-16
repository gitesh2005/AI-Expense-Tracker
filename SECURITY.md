# Backend security

The backend uses Spring Security, BCrypt credentials, short-lived signed bearer tokens, and MongoDB. Derive identity from the verified principal. Scope every account-specific MongoDB operation to that owner, including reads, writes, deletes, exports and archive operations. The frontend is a separate trust boundary and its validation and navigation guards cannot grant access.

Keep database connection strings, Groq credentials and signing material in the approved local or hosted secret store. Use synthetic accounts, tokens and loopback services for tests. Keep credentials, hashes, authorization headers, financial records, receipt images, and provider request or response bodies out of logs and public fixtures. Any real exposed credential requires an approved rotation and incident response.

Treat all requests, uploaded content and AI responses as untrusted. Preserve bounded decimal validation, validate ownership and input on the server, and return safe structured errors. Keep security fixes compatible with the published [frontend integration contract](FRONTEND_INTEGRATION_CONTRACT.md), and use isolated regression tests for any intentional contract change before coordinating a release.

Report a suspected vulnerability privately through [GitHub Security](https://github.com/gitesh2005/AI-Expense-Tracker/security), if private reporting is enabled, or contact the repository maintainer privately. Share the affected revision and a concise description with sensitive data removed. Keep account data and credentials out of public issues.
