# Sample-Notes Sync-Server

Kleiner Standalone-Server für die Synchronisation zwischen der **SampleHaus-App (iPhone)**
und der **Sample-Notes-Erweiterung (Browser)**. Ein Container, keine Abhängigkeiten,
Zustand in einer JSON-Datei.

Protokoll: `POST /api/sampling/sync`, Auth per Header `X-Sample-Notes-Token`.
Merge-Regeln identisch zu `sync.js` der Erweiterung (kommutativ, idempotent,
Tombstones mit 180 Tagen TTL, eingefrorene Legacy-ID-Formel).

## Einrichten (Docker)

```sh
# Ordner auf den Server kopieren, dann dort:
cd sampling-sync-server

# Eigenes Token erzeugen und als .env ablegen
echo "SAMPLE_NOTES_TOKEN=$(openssl rand -hex 32)" > .env

docker compose up -d --build
```

Der Server lauscht dann auf Port **8787** (in `docker-compose.yml` änderbar),
der Zustand liegt in `./data/state.json` (regelmäßig mitbackupen).

Kontrolle: `curl http://<server>:8787/health` → `{"ok":true,"songs":…,"entries":…}`

## HTTPS (empfohlen im Internet)

Der Container spricht nur HTTP. Für Erreichbarkeit aus dem Internet einen
Reverse-Proxy mit TLS davor schalten (Caddy/Nginx/Traefik), z. B. mit Caddy:

```
sync.example.de {
    reverse_proxy 127.0.0.1:8787
}
```

Beide Seiten senden das Token nur im Header; trotzdem gilt: ohne TLS niemals
ins offene Internet stellen, nur im heimischen Netz oder hinter TLS.

## In der App eintragen (iPhone)

Sample-Einstellungen → Server-URL `https://sync.example.de` (ohne `/api/...`),
Token aus der `.env`. Die App gleicht beim Start, 4 s nach jeder Änderung und
per „Jetzt synchronisieren“ ab.

## In der Erweiterung eintragen (Browser)

Einstellungen → „Synchronisation zwischen Geräten“ → Server-URL und Token
eintragen, Speichern. „Jetzt synchronisieren“ nutzt dann den Server; die
Sync-Datei im Cloud-Ordner bleibt daneben gültig und unangetastet.

## Verhalten im Detail

- Jeder POST führt lokal (Server) + eingehend zusammen und gibt das Ergebnis
  zurück; App und Erweiterung führen das nochmals mit ihrem Stand zusammen.
  Merge ist kommutativ und idempotent, dadurch konvergieren alle Geräte.
- Gelöschte Einträge werden als Tombstones (ID → Zeitpunkt) verteilt und nach
  180 Tagen aufgeräumt.
- Abgleiche laufen serverseitig nacheinander (kein paralleles
  Read-Modify-Write auf `state.json`); gespeichert wird atomar (tmp + rename).
- Eine unlesbare `state.json` wird **nie überschrieben**: der Endpunkt
  antwortet dann mit 500, bis jemand die Datei geprüft hat.
- Antwortformat ist das Sync-Datei-Format (`app`, `version`, `updatedAt`,
  `history`, `tombstones`); App und Erweiterung parsen beide.
