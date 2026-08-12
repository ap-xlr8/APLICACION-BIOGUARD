# Informe DevSecOps — APLICACION-BIOGUARD (Android Móvil)

**Fecha:** 2026-08-10
**Repo:** `ap-xlr8/APLICACION-BIOGUARD` · **Rama:** `main`
**Stack:** Android/Kotlin, Compose, Room + SQLCipher, Retrofit/OkHttp, Wear Data Layer

---

## 1. Exposición de información sensible

**Veredicto: NO se encontraron credenciales reales** en archivos versionados ni en el historial git.

| Elemento | Estado |
|---|---|
| Claves Firebase/FCM (`AIza…`, `AAAA…`) | ✅ No existe `google-services.json`; la app no usa Firebase |
| Claves Stripe/API/tokens | ✅ Ninguna |
| `keystore.properties` / keystores | ✅ Solo `keystore.properties.example` con **placeholders**; keystore real llega por GitHub Secrets |
| `local.properties` | ✅ NO versionado (solo `sdk.dir`) |
| Tokens de sesión | ✅ Solo en memoria / almacenamiento cifrado |
| `.gitignore` | OK — ignora `local.properties`, `*.keystore`, `*.jks`, `*.p12`, `*.jceks`, `keystore.properties`, `*.apk`, `*.aab`. **Faltan:** `google-services.json`, `*.key`, `*.pem`, `*.cer` |

**Notas:**
- `network/Constants.kt:4` — URL base del backend hardcodeada (no secreto, pero convendría inyectarla por entorno).
- `network/RetrofitClient.kt:140-148` — pins de certificado SHA-256 (no secretos, pero visibles; rotación operativa delicada).

---

## 2. CI/CD — DevSecOps

### `.github/workflows/ci.yml`
- Job `test`: unit tests, `lintDebug`, SBOM CycloneDX.
- Job `build` (solo push a main): restaura keystore desde `secrets.BIOGUARD_KEYSTORE_BASE64`, firma con `BIOGUARD_STORE_PASSWORD`/`KEY_ALIAS`/`KEY_PASSWORD` (env), verifica firma con `apksigner`, genera `SHA256SUMS.txt`, sube APK/AAB.

### `.github/workflows/security.yml`
- **CodeQL** (java-kotlin), **Gitleaks**, **dependency-review** (PR, fail high), **Trivy** sobre SBOM (HIGH/CRITICAL, exit-code 1). Acciones pinneadas por SHA.

**Ausencias:** sin deploy a Play/Firebase App Distribution (distribución manual documentada); **sin Dependabot/Renovate**.

---

## 3. Configuración de seguridad Android

- `usesCleartextTraffic="false"` + `networkSecurityConfig` (trust anchors de sistema); variante debug permite cleartext solo a `10.0.2.2`/localhost. ✅
- `allowBackup="false"` + reglas de extracción de datos. ✅
- `compileSdk=36`, `minSdk=28`, `targetSdk=36`.
- **R8/ProGuard activado** en release (`isMinifyEnabled=true`, `isShrinkResources=true`).
- Firma release solo desde `keystore.properties` local o env vars; los tasks fallan si faltan credenciales. ✅

**Componentes exportados:**
- ⚠️ `WearDataListenerService` `exported="true"` (necesario para Wear OS) pero **no verifica `sourceNodeId` contra el nodo confiable** — el listener en proceso (`WearableConnector.kt:451-456`) sí lo hace. Inconsistencia de modelo de confianza.
- ⚠️ `BootReceiver` `exported="true"` — innecesario (BOOT_COMPLETED se recibe también con `exported="false"`).
- `BioGuardMonitoringService` y `FileProvider` `exported="false"`. ✅
- Permisos razonables; `ACCESS_BACKGROUND_LOCATION` sensible (justificado por el Guardián Nocturno, revisar solicitud runtime).

---

## 4. Manejo de datos

**Bien implementado:**
- Tokens en `SecureTokenStorage` (DataStore cifrado **AES/GCM 256-bit** con clave en Android Keystore).
- BD **Room + SQLCipher cifrada** con migración desde BD plana y borrado seguro.
- **Certificate pinning** en el cliente HTTP principal.
- Anti-screenshots (`FLAG_SECURE`), auto-logout 15 min, detección de root.

**A mejorar:**
- ⚠️ `refreshClient` (usado para `POST /api/Auth/refresh`, `RetrofitClient.kt:102-123`) se construye **sin** `certificatePinner`.
- ⚠️ **PII del paciente** (nombre, perfil biométrico, `patient_id`) en `UserPreferences` DataStore **sin cifrar**.
- ⚠️ Logs de datos de salud (BPM, alertas) y **body HTTP completo** en debug (`RetrofitClient.kt:86-100`) sanitizando solo `password`/`Authorization` — OTP/refresh tokens del body no se sanitizan; y varios logs de salud no están condicionados por `BuildConfig.DEBUG`.
- Log de payload QR de emparejamiento (primeros 80 chars) en `DeviceViewModel.kt:50`.
- `MainActivity.kt:126-135` — detección de root básica sin bloqueo ni Play Integrity.

---

## 5. Dependencias

| Dependencia | Versión | Observación |
|---|---|---|
| **androidx.biometric** | **1.2.0-alpha05** | ⚠️ ALPHA en producción → usar 1.1.0 estable |
| **Retrofit** | **2.11.0** | ⚠️ Desactualizado (existen 2.12.0 / 3.0.0) |
| OkHttp 4.12.0, Room 2.8.4, Hilt 2.60.1, security-crypto 1.1.0, AGP 9.2.1, Kotlin 2.2.10 | — | OK |

- Wrapper Gradle **pinneado** (9.4.1) con `validateDistributionUrl=true`; `gradle-wrapper.jar` commiteado. ✅
- **Sin Dependabot/Renovate** (mitigado por Trivy sobre SBOM en CI).

---

## 6. Priorización

| # | Severidad | Acción |
|---|---|---|
| 1 | Media | Verificar `sourceNodeId` en `WearDataListenerService` (confiar solo en el nodo pareado) |
| 2 | Media | Añadir `certificatePinner` al `refreshClient` (o compartir el OkHttp client) |
| 3 | Media | Envolver logs de datos de salud y body HTTP en `BuildConfig.DEBUG` y sanitizar OTP/refresh tokens |
| 4 | Media | Cifrar PII del paciente en DataStore (o moverla a almacenamiento cifrado) |
| 5 | Baja | Cambiar `androidx.biometric 1.2.0-alpha05` → versión estable; actualizar Retrofit |
| 6 | Baja | `BootReceiver`: `exported="false"` |
| 7 | Baja | Añadir Dependabot; completar `.gitignore` (`google-services.json`, `*.pem`, `*.key`) |
| 8 | Info | Evaluar deploy automatizado (Play/Firebase App Distribution); Play Integrity para root |
