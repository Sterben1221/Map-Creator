# Instalación

## Con GitHub, desde el teléfono

1. Creá un repositorio vacío.
2. Subí `PS1-PS2-Map-Creator.zip` a la raíz, sin descomprimirlo (**Add file > Upload files**).
3. Creá el archivo `.github/workflows/apk.yml` con el contenido entregado (**Add file > Create new file**; al escribir cada `/` GitHub arma la carpeta).
4. En **Actions** aparece «Compilar APK». Cuando termina en verde, el APK está en **Releases**.

El flujo descomprime el ZIP y guarda el código ordenado en carpetas. Para actualizar, subí un ZIP nuevo con el mismo nombre.

Si la publicación falla por permisos: **Settings > Actions > General > Workflow permissions > Read and write permissions**.

## Instalar el APK

1. Abrí el APK descargado.
2. Si Android lo pide, permití instalar aplicaciones de esa fuente.
3. Tocá **Instalar**.

Las versiones siguientes se instalan encima y conservan los proyectos, porque todas usan la misma clave.

## Con Gradle

Hace falta JDK 17, el SDK de Android con la plataforma 35 y Gradle 8.9 o posterior (probado para 8.11.1). El repositorio no incluye `gradle-wrapper.jar`; `gradle wrapper` lo genera.

```
gradle wrapper --gradle-version 8.11.1
./gradlew :app:assembleRelease     # APK: app/build/outputs/apk/release/app-release.apk
./gradlew :pruebas:test            # pruebas automáticas
./gradlew :pruebas:ejemplos        # regenera los ejemplos
```

En Windows usá `gradlew.bat`.

## Con Android Studio

**File > Open**, elegí la carpeta, esperá la sincronización y usá **Build > Build APK(s)**.

## Sobre la clave de firma

`app/clave-personal.p12` es una clave de uso personal que está a la vista en el repositorio. Sirve para instalar en tu teléfono. No la uses para publicar en una tienda: cualquiera que la tenga puede firmar como vos.
