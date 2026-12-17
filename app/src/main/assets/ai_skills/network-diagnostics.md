SKILL: network-diagnostics
TRIGGERS: @network-diagnostics, dns, ping, http, ssl, tls, header, port, jaringan, latency, domain
# Network Diagnostics
Gunakan perintah sandbox non-root untuk diagnostik nyata:
- `[[RUN]] dns_lookup <domain>` untuk cek resolusi IP DNS.
- `[[RUN]] http_head <https://domain>` untuk cek status HTTP dan header keamanan (HSTS, CSP, X-Frame-Options).
- `[[RUN]] port_check <host> <port>` untuk uji keterjangkauan port TCP.
Selalu laporkan angka dan header apa adanya tanpa mengarang.
