# Manual

## Inicio

**Crear proyecto** pide nombre, plataforma y tamaño de la cuadrícula 2D. **Abrir o importar** lee archivos `.mcproj`. El botón de tres puntos de cada proyecto permite renombrar, duplicar, exportar y eliminar.

| Plataforma | Qué cambia |
|---|---|
| PS1 | Piezas y texturas de baja resolución con paleta; el visor imita temblor de vértices, texturas sin perspectiva, 240 líneas y color de 15 bits |
| PS2 | Piezas con más polígonos, texturas de color completo |
| PS1+PS2 | Permite elegir el estilo de cada pieza y convertir recursos de PS1 |

La plataforma se puede cambiar después desde el editor.

## Pantalla del editor

En vertical hay una fila angosta arriba, el mapa, y una fila de herramientas abajo.

- El primer botón de abajo abre la lista de paneles; el **+** abre Construir (o Tiles, en 2D).
- Los paneles se agrandan, achican o cierran arrastrando su encabezado, o con sus botones.
- Duplicar, eliminar, propiedades y los ejes aparecen al elegir algo.
- El botón de las cuatro esquinas deja solo el mapa. El mismo botón, o Atrás, trae todo de vuelta.
- Mantené apretado un icono para ver su nombre. En Ajustes se puede volver a los botones grandes con nombre.

## Visor 3D

| Acción | Gesto | Botón |
|---|---|---|
| Seleccionar | Toque | Panel Objetos |
| Girar la cámara | Un dedo en el vacío, o dos dedos rotando | Cámara > Girar |
| Desplazar | Dos dedos | Cámara > Vuelo |
| Acercar | Dos dedos | Cámara > Acercar y Alejar |
| Menú del objeto | Mantener apretado | Barra inferior |

En el botón de la cámara están perspectiva, superior, frontal y lateral, el alambre y los efectos de época.

## Transformar

Elegí **Mover**, **Rotar** o **Escalar**. Arrastrá el objeto o uno de sus ejes de color: X rojo, Y verde, Z azul. Los botones X, Y y Z fijan un eje; **−** y **+** hacen un paso exacto. **Ajustar** activa los pasos fijos, cuya medida se elige en Propiedades.

**Varios** suma o quita objetos de la selección. Los grupos se eligen enteros; para tocar una pieza suelta, activá «Elegir piezas dentro de los grupos» en Objetos.

## Construir

- **Piezas**: plano, cubo, pared, suelo, techo, escalera, plataforma, rampa, columna, edificio, terreno y camino. Sus medidas se cambian en Propiedades. Zona marca si es interior o exterior.
- **Habitaciones**: crea suelo, paredes y techo editables. En Propiedades se abren puertas por lado. Con dos habitaciones elegidas, **Conectar** abre las puertas y agrega un pasillo recto o en L. Tienen que estar a la misma altura y no superponerse.
- **Categorías**: cajas, barriles, árboles, rocas, puertas, ventanas, paredes, escaleras, vehículos, contenedores, muebles y militar.

### Colocar tocando

1. Elegí una pieza. Aparece una barra chica con su nombre.
2. Tocá el lugar. Cada toque coloca otra.
3. Arrastrá para dar tamaño: el largo en paredes, caminos, escaleras y rampas; el rectángulo en suelos, techos, plataformas, edificios, terrenos, habitaciones, zonas y colisiones. Los objetos de la biblioteca siguen al dedo.
4. El tilde o Atrás terminan. La barra también permite girar la próxima pieza 90° y colocarla en el centro de la vista.

Mientras colocás, la cámara se maneja con dos dedos. Apoyar el segundo dedo a mitad de un arrastre cancela esa pieza.

### Imán

Al colocar o mover, las piezas se pegan o alinean con los bordes cercanos y una línea celeste muestra dónde. Las paredes cierran las esquinas sin huecos. Los techos se apoyan sobre las paredes. Se apaga en Propiedades > Ajuste al mover. Las piezas giradas en diagonal no se pegan.

Las puertas encajan en una abertura cercana y toman su medida. En la pared de una habitación abren su propio hueco. En una pared suelta quedan apoyadas, sin perforarla: para eso usá «Pared con abertura». Las ventanas nunca perforan la pared.

**Apoyar sobre lo de abajo**, en el menú del objeto, lo baja hasta el suelo.

## Editar geometría

- **Vértices**: tocá un vértice y arrastralo. El radio arrastra también los cercanos.
- **Caras**: tocá caras para extruir, borrar o dar material.
- **Esculpir**: arrastrá sobre un terreno para levantar o hundir.
- En Propiedades: reducir, subdividir, soldar, suavizar, facetar, invertir y recalcular UV.

Si modificás la geometría a mano, la pieza deja de tener medidas paramétricas. Una habitación girada o escalada pasa a ser un grupo común.

## Materiales y texturas

En **Materiales** se define color, textura, repetición, escala, posición, rotación, sombreado y transparencia. En **Texturas** se importan PNG, JPG, BMP y TIM, se crean texturas por patrón y se arman atlas.

Al tocar una textura se abre su editor: lápiz, borrador, relleno, tomar color, resolución, reducción a 16 o 256 colores, brillo, contraste, saturación y exportación.

## Mapa 2D

Pintar, borrar, rectángulo, rellenar y tomar tile trabajan sobre la capa activa. Seleccionar marca una zona para copiar, cortar, duplicar o pegar. En **Colisión** se pinta el tipo de cada celda.

En **Mapa**: tamaño, medida de celda, imagen de fondo, creación de tiles a partir de una imagen y **Generar mapa 3D**.

## Colisiones

Se ven solo con el panel Colisión abierto, al colocar una o al tener una elegida. Para verlas siempre: botón de la cámara > «Colisiones: ver siempre».

Tipos: transitable, bloqueada, daño, agua y activación. Se crean sueltas (caja o cilindro) o a partir de los objetos elegidos (caja, cilindro o geometría simplificada). **Crear superficie transitable** toma las caras cuya pendiente se puede caminar. Las colisiones de un objeto se mueven con él. Las de geometría simplificada solo acompañan el giro en el eje Y: después de inclinar un objeto, volvé a crearlas.

## Juego

Aparición de jugador, enemigos y objetos, puntos de control, objetivos, puertas, escaleras, zonas de interacción, combate y seguras, rutas y luces. La etiqueta y el valor se exportan tal cual para que los lea tu motor.

### Probar mapa

Está en el menú de tres puntos y en el panel Juego. Recorrés el mapa en primera persona desde la aparición del jugador.

- Pulgar izquierdo: caminar. Pulgar derecho: mirar. Círculo de la derecha: saltar.
- La flecha vuelve al inicio. La cruz o Atrás terminan la prueba y la cámara queda como estaba.
- Se prueban paredes, escaleras, rampas, agua, daño, objetos, zonas y puntos de control. Las puertas aparecen abiertas y no hay enemigos.

### Optimizar

Está en Exportar. Al elegir un nivel se ve cuántos triángulos, vértices y memoria de texturas se ahorran. «Recorrer optimizado» abre Probar mapa con esa versión. El detalle de cada nivel está en EXPORTACION.md.

## De PS1 a PS2

1. Menú > **Importar**, marcá «PS1» y elegí juntos el modelo (OBJ, GLB o TMD) y sus texturas (PNG o TIM).
2. En **PS1 a PS2**, ajustá las opciones y tocá **Convertir a PS2**. Sin selección, convierte todo.
3. El informe detalla cada textura y malla antes y después.

La conversión amplía texturas y suaviza escalones de color, suelda vértices, subdivide, redondea, recalcula normales y cambia el sombreado. No inventa detalle que el original no tenía. El camino inverso, **Reducir a PS1**, baja polígonos y colores.

## Guardar

El asterisco junto al nombre indica cambios sin guardar. La copia automática es aparte: si la aplicación se cierra, al abrir el proyecto ofrece recuperarla.
