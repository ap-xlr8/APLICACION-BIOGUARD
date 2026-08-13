# Manual de Procedimiento: Rotación de Certificados SSL y Certificate Pinning

## 📌 Contexto
La aplicación **BioGuard Móvil** utiliza `CertificatePinner` en OkHttp ([RetrofitClient.kt](file:///c:/Users/alexi/OneDrive/Pictures/POKEMON/EDEL2.0/BioGuardMovil%20%281%29/BioGuardMovil/app/src/main/java/com/bioguard/movil/network/RetrofitClient.kt)) para prevenir ataques Man-in-the-Middle (MITM). 

Para evitar bloqueos operacionales (*Lockout*) cuando los certificados SSL del backend (Ondigitalocean / Let's Encrypt) sean renovados o rotados, se debe seguir estrictamente este procedimiento.

---

## 🔑 Estructura de Pins Actuales
Actualmente la aplicación mantiene **doble pinning** (Llave Primaria + Llave de Respaldo CA):
1. **Pin Primario (DigitalOcean / Server Leaf):** `sha256/k2v657xBsOVe1PQRwOsHijBOjVCoGvt522LhZUTP618=`
2. **Pin de Respaldo (ISRG Root X1 / Let's Encrypt Root):** `sha256/C5+lpZ7FnnMIwYoiG2wxScIEAHB2MpnUzz8xBkuybXo=`

---

## 🔄 Procedimiento de Rotación (SOP)

### 1. Obtener el Hash SHA-256 del Nuevo Certificado
Ejecutar el siguiente comando `openssl` sobre el dominio del backend o el nuevo archivo `.crt` / `.pem`:

```bash
# Opción A: Desde el servidor remoto
openssl s_client -connect bioguard-api-lkvnq.ondigitalocean.app:443 -servername bioguard-api-lkvnq.ondigitalocean.app | openssl x509 -pubkey -noout | openssl pkey -pubin -outform der | openssl dgst -sha256 -binary | openssl base64

# Opción B: Desde archivo certificado .crt/.pem
openssl x509 -in nuevo_certificado.pem -pubkey -noout | openssl pkey -pubin -outform der | openssl dgst -sha256 -binary | openssl base64
```

### 2. Transición Progresiva (Estrategia Overlap / Detección Previa)
**REGLA DE ORO:** NUNCA reemplazar la llave antigua de golpe sin haber desplegado primero la versión móvil que contiene AMBOS pins.

1. **Paso 1 (Pre-despliegue Móvil):** Agregar el *NUEVO PIN* como pin secundario en [RetrofitClient.kt](file:///c:/Users/alexi/OneDrive/Pictures/POKEMON/EDEL2.0/BioGuardMovil%20%281%29/BioGuardMovil/app/src/main/java/com/bioguard/movil/network/RetrofitClient.kt).
   ```kotlin
   val certificatePinner = CertificatePinner.Builder()
       .add("bioguard-api-lkvnq.ondigitalocean.app", "sha256/NUEVO_HASH_SHA256...") // Nuevo Pin
       .add("bioguard-api-lkvnq.ondigitalocean.app", "sha256/k2v657xBsOVe1PQRwOsHijBOjVCoGvt522LhZUTP618=") // Pin Actual
       .add("bioguard-api-lkvnq.ondigitalocean.app", "sha256/C5+lpZ7FnnMIwYoiG2wxScIEAHB2MpnUzz8xBkuybXo=") // Respaldo CA Root
       .build()
   ```
2. **Paso 2 (Publicación de App Móvil):** Publicar la versión actualizada en tiendas o despliegue interno.
3. **Paso 3 (Rotación en Servidor Backend):** Aplicar el nuevo certificado SSL en DigitalOcean.
4. **Paso 4 (Limpieza):** En la siguiente versión menor, remover el pin obsoleto.

---

## 🚨 Plan de Emergencia (En caso de Lockout Imprevisto)
Si el certificado del servidor cambia sin haber actualizado la app y los clientes pierden conexión:
1. Utilizar el respaldo de la CA raíz (`ISRG Root X1`), que mantendrá la conexión válida si el nuevo certificado proviene de Let's Encrypt.
2. Inyectar `BIOGUARD_BASE_URL` o emitir un hotfix urgente compilado por CI/CD.
