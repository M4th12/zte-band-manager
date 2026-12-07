# ZTE Band Manager

App Android in **Kotlin + Jetpack Compose (Material You)** per monitorare il segnale radio e gestire bande LTE, modalità di rete e DNS sui router ZTE 4G/5G tramite interfaccia web GoForm (`/goform/*`), basata sui comandi di [zte-v3.0b.min.txt](https://miononno.it/files/zte-v3.0b.min.txt) di Miononno.

## Funzionalità principali

- **Configurazione iniziale guidata**: al primo avvio permette di impostare rapidamente nickname, IP (con chip rapidi `192.168.0.1`, `192.168.1.1`, `192.168.32.1`, `192.168.8.1`) e credenziali, oppure di importare subito un backup `.json`.
- **Dashboard Segnale & Cella**:
  - Metriche **RSRP**, **RSRQ**, **SINR** (e **5G NR** quando esposte dal firmware) con grafici sparkline a 30 campioni.
  - Badge **4G / 4G+ CA / 5G NR**, banda principale, bande aggregate (**SCell CA**), bande bloccate, **RSSI**, **WAN IP**, **eNB ID**, **Cell ID**, **PCI** / **EARFCN**.
  - Collegamento diretto alla BTS su **LTE Italy** con normalizzazione PLMN italiani (`22201`, `22299`, `22250`).
- **Traffico & Velocità**: velocità DL/UL istantanea, durata connessione e contatori sessione/mensili (quando supportati dal router).
- **Selezione Bande LTE (`SET_LTE_BAND_LOCK`)**:
  - Chip interattivi (`B1`–`B43`): tocco per attivare/disattivare, pressione prolungata per impostare la banda primaria (`m`).
  - Supporto espressioni personalizzate (`1+3+20`, `3m+1+7`, `AUTO`), **Force 4G** (`Only_LTE`) e **Preset rapidi** a 1 tap.
- **Modalità Rete (`SET_BEARER_PREFERENCE`)**: selezione rapida tra `Auto`, `Solo 4G`, `5G + 4G`, `Solo 5G`, `4G + 3G`, `Solo 3G`, `Solo 2G`.
- **DNS Router (`ROUTER_DNS_SETTING`)**: passaggio tra DNS automatici del provider, preset rapidi (**Cloudflare**, **Google**, **Quad9**) o DNS primario/secondario personalizzati.
- **Profili Router Multipli & Backup JSON**: salvataggio di più router con cambio rapido dalla barra superiore ed export/import della configurazione (`routers` + `presets`) in formato JSON (`zte-band-backup.json`).
- **Autenticazione ZTE adattiva**: rilevamento automatico da `/index.html`, `config.js` e `service.js` per supportare gli schemi `WEB_ATTR_IF_SUPPORT_SHA256` (`0`, `1`, `2`), `HAS_MULTI_USER`, token `AD` (MD5/SHA-256) e protezione anti-blocco tramite `psw_fail_num_str`.

## Struttura del progetto

- `app/src/main/java/it/zteband/manager/zte/`
  - `ZteRouterClient.kt`: client HTTP OkHttp per autenticazione, polling, cambio bande, modalità rete, DNS e riavvio (`REBOOT_DEVICE`).
  - `ZteCrypto.kt`: funzioni crittografiche MD5, SHA-256 (`AD`, `LD`, `Base64`).
  - `ZteBandUtils.kt`: parsing espressioni bande, decodifica bitmask esadecimali, parsing `lte_ca_scell_info`, calcolo eNB ID, validazione DNS.
  - `ZteModels.kt`: modelli dati per profili, snapshot segnale, preset ed eccezioni API.
- `app/src/main/java/it/zteband/manager/data/`
  - `RouterPreferences.kt`: persistenza locale in `SharedPreferences` ed export/import backup.
  - `ConfigBackupCodec.kt` & `JsonParser.kt`: serializzazione/parsing JSON pure-Kotlin.
- `app/src/main/java/it/zteband/manager/ui/`
  - `BandManagerViewModel.kt` & `BandManagerScreen.kt`: stato UI, polling automatico e interfaccia Compose Material 3 / Material You.

## Compilazione e Test

Requisiti: **JDK 17** e **Android SDK (API 35)**.

```bash
# Esegui tutti gli unit test (incluse simulazioni MockWebServer)
./gradlew testDebugUnitTest

# Compila l'APK debug
./gradlew assembleDebug
```

### Build Release firmata

Il progetto è configurato in `app/build.gradle.kts` per usare R8 (`isMinifyEnabled = true`, `isShrinkResources = true`) leggendo un file `keystore.properties` nella root (escluso da Git insieme a `keystore/`):

```properties
storeFile=keystore/zte-release.jks
storePassword=YOUR_STORE_PASSWORD
keyAlias=YOUR_KEY_ALIAS
keyPassword=YOUR_KEY_PASSWORD
```

Poi compila con:

```bash
./gradlew assembleRelease
```

## Crediti

- Protocollo e comandi GoForm basati sullo script `zte-v3.0b.min.txt` di [Miononno](https://youtube.com/@miononno).
