# Security Policy

## Supported Versions

AirFlix actively maintains and provides security updates for the following releases:

| Version | Supported          |
| ------- | ------------------ |
| 1.1.x   | :white_check_mark: |
| < 1.1.0 | :x:                |

## Reporting a Vulnerability

We take the security of AirFlix and our users seriously. If you discover a security vulnerability, please follow responsible disclosure:

1. **Do not** report security vulnerabilities through public GitHub issues or discussions.
2. Email the lead maintainer directly:
   - **Contact**: `tstarkx103@gmail.com`
   - **Subject**: `[SECURITY] AirFlix Vulnerability Report`
3. Include the following details in your report:
   - Description of the vulnerability and potential impact.
   - Detailed step-by-step instructions or proof-of-concept to reproduce the issue.
   - Any proposed remediation or patches if available.

### Response Timeline
- **Initial Acknowledgement**: Within 48 hours of report receipt.
- **Vulnerability Assessment**: Within 5 business days with triage status.
- **Resolution & Release**: A fix will be developed and released in a security patch release prior to any public disclosure.

## Security Architecture

AirFlix incorporates key security practices across its codebase:
- **Sandbox Isolation**: JavaScript-based provider scrapers run inside isolated sandboxes without direct arbitrary filesystem or process access.
- **Network Protection**: Enforces HTTPS/TLS for remote streams and API endpoints, with optional DNS-over-HTTPS (DoH) resolution.
- **Zero Telemetry**: No third-party analytics, user tracking, or telemetry trackers are embedded in the application.
- **Credential Safety**: User credentials, playback history, and download data remain stored strictly on the local device.
