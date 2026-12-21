# Password management and recovery

Logins use `username` and `current-password` autocomplete roles. Registration and password-change forms use `new-password`. Chrome and other password managers decide whether to display a save or update prompt based on the browser profile, its settings and the site. Check the prompt in a regular Chrome profile with password saving enabled.

## Email configuration

Set `ACCOUNT_MAIL_API_KEY` and `ACCOUNT_MAIL_FROM` in the backend host's secret configuration. Use a verified Brevo transactional sender. Set `ACCOUNT_MAIL_ORIGIN` to the exact HTTPS frontend origin without a trailing slash. Use separate staging and production credentials. Disable provider click tracking for reset and verification messages. When all three variables are absent, login and password change work and recovery requests still receive a neutral response. The email worker does not send messages until configured.

Registration schedules an ownership verification email. Signed-in users can resend from Account security. Existing accounts can sign in while unverified. A completed reset also verifies ownership of the address. The service caps outstanding proofs to one per account and purpose. Recovery responses do not reveal whether an account exists.

## Password changes and sessions

MongoDB stores BCrypt password hashes and SHA-256 digests of random proofs. Reset links expire after 30 minutes. Email verification links expire after 24 hours. A database update atomically consumes each proof. Password reset and change revoke previous access and refresh credentials by changing the account's credential version. Both flows require a fresh sign-in afterward.

Deploy the backend before enabling the matching frontend. Accounts without a credential version remain usable. If rolling back after any password changes or resets, keep credential-version enforcement in the backend rollback build. The release preceding this feature cannot enforce newer credential versions.
