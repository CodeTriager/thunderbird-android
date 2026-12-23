# Fork: Sync und Updates

- `feature/account-filter-bar` enthält das Original plus eigene Änderungen und ist der Standard-Branch.
- **Fork - Upstream sync** (samstags oder von Hand) merged das Original. Gepusht wird nur, wenn es keine Konflikte
  gibt und Build und Tests durchlaufen.
- **Fork - Release APK** läuft bei jedem Push auf den Branch und veröffentlicht die APK als GitHub-Release.

## Einmalig einrichten

1. **Settings → General → Default branch**: `feature/account-filter-bar`. Nur dort laufen zeitgesteuerte Workflows.
2. **Token anlegen**: GitHub → Settings → Developer settings → Fine-grained tokens. Nur dieses Repo auswählen,
   Rechte *Contents* und *Workflows* jeweils *Read and write*.
3. **Settings → Secrets and variables → Actions**: Token als `FORK_SYNC_TOKEN` speichern. `DEBUG_KEYSTORE_BASE64` muss
   ebenfalls vorhanden sein.
4. **Actions**: „Fork - Upstream sync“ öffnen, falls nötig aktivieren und einmal mit „Run workflow“ starten.
5. Optional **Settings → General → Features → Issues** einschalten. Dann gibt es bei Problemen ein Issue.

Der Sync prüft das Token bei jedem Lauf und legt dafür kurz den Branch `fork-sync-token-check` an. Läuft das Token ab, schlägt der Sync fehl. Dann ein neues anlegen und das Secret ersetzen.

## Updates aufs Handy

In Obtainium „App hinzufügen“ und `https://github.com/CodeTriager/thunderbird-android` eintragen.

## Konflikte

```bash
git fetch https://github.com/thunderbird/thunderbird-android main
git merge FETCH_HEAD   # Konflikte lösen
./gradlew :app-thunderbird:dependencyGuardBaseline
```

Danach committen und pushen.
