# Bitácora para Android

Lector offline de chats de WhatsApp exportados (.zip o .txt). App nativa (Kotlin + Jetpack Compose, Material 3).

## Compilar en GitHub (sin instalar nada)
1. Crea un repositorio en GitHub y sube TODO el contenido de esta carpeta (que `settings.gradle.kts` quede en la raíz del repositorio).
2. Crea el archivo `.github/workflows/build.yml` con el contenido que te di en el chat (la carpeta oculta `.github` no se sube al arrastrar el zip).
3. Entra en la pestaña **Actions** → «Build APK» → **Run workflow** (o simplemente haz un push).
4. Al terminar, abre la ejecución y descarga el artefacto **Bitacora-APK** (contiene `app-debug.apk`). Instálalo en el teléfono (permite «instalar apps de origen desconocido»).

## Uso
- «Importar chat»: elige el .zip (con multimedia) o el .txt exportado por WhatsApp.
- También puedes compartir el chat desde WhatsApp (Exportar chat → Bitácora).
