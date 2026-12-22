# Security Policy

## Supported Versions

Security fixes are applied to the latest state of the default branch (`main`) and the most recent release tag.

| Version | Supported |
| --- | --- |
| Latest release (`1.0.9` / `main`) | Yes |
| Older versions | No |

## Reporting a Vulnerability

**Please do not report security vulnerabilities through public GitHub issues.**

If you discover a security vulnerability in Loggy (for example, a native C++ memory-safety bug, unsafe media/storage handling, or an unintended permission/data exposure issue), please report it privately using **GitHub Security Advisories / Private Vulnerability Reporting**:

1. Go to [https://github.com/ScreenyHD/loggy/security/advisories](https://github.com/ScreenyHD/loggy/security/advisories).
2. Click **"Report a vulnerability"** to submit a private report to the repository maintainers.

If private vulnerability reporting is not yet enabled on the repository, open a minimal GitHub issue asking the maintainer (`ScreenyHD`) for a private reporting channel **without** including exploit details or sensitive information.

### What to Include
- A concise description of the vulnerability and its potential impact.
- Affected app version (`versionName` / commit hash), device model, and Android version (if relevant).
- Clear steps to reproduce or a proof of concept.
- Any suggested mitigation or patch, if available.

## Response Expectations

Loggy is an open-source, maintainer-led project. Maintainers aim to acknowledge private reports promptly, assess severity and reproducibility, and coordinate a fix before public disclosure.
