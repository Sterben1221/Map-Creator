# Exportador para DEADLOCK: HOSTILE VECTOR

La aplicación está preparada para sumar exportadores, pero **el de DEADLOCK todavía no existe**: hace falta conocer cómo carga los mapas ese motor. Mientras tanto se puede leer `mapa.h` o `nivel.json`.

## Qué hay que definir

- Estructuras o archivo que lee el motor, y si es texto o binario.
- Escala, ejes y sentido de las caras.
- Formato de vértice, tamaño de los índices y si usa tiras o listas.
- Formato y ubicación de texturas, y límites de tamaño.
- Cómo representa colisiones, apariciones, puertas y eventos.

## Cómo agregarlo

1. Creá `exporters/src/main/kotlin/com/mapcreator/exporters/DeadlockExporter.kt`:

```kotlin
package com.mapcreator.exporters

import com.mapcreator.core.*

object DeadlockExporter : MapExporter {
    override val id = "deadlock"
    override val title = "DEADLOCK: HOSTILE VECTOR"
    override val description = "Nivel para el motor del juego"
    override val targets = setOf(Platform.PS2, Platform.COMBINED)

    override fun export(p: Project, o: ExportOptions): ExportResult {
        val files = LinkedHashMap<String, ByteArray>()
        val warnings = ArrayList<String>()
        for (obj in Bake.objects(p, o)) {
            for (part in Bake.parts(p, obj)) {
                // Geometría en coordenadas de mundo, con las UV del material ya aplicadas.
                val mesh = MeshOps.transform(part.mesh, obj.matrix)
                // Escribir acá la estructura que espera el motor.
            }
        }
        // p.collisions, p.markers, p.rooms y p.settings tienen el resto del nivel.
        return ExportResult(files, warnings)
    }
}
```

2. En `MainActivity.onCreate`, antes de `setContent`, registralo: `ExporterRegistry.register(DeadlockExporter)`.

La pantalla Exportar lo muestra sola. `ConsoleExporter.collisionMesh` convierte cualquier colisión en triángulos y `TexOps` ajusta texturas. `Ps2Exporter` sirve como ejemplo completo.
