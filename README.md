# Simulación paralela de evacuación por tsunami — Iquique

Proyecto final de Computación Paralela y Distribuida (dictado en Java).
Simula la evacuación de miles de personas (agentes) en una ciudad costera
real de Chile (Iquique) tras un terremoto, usando la red de calles de
OpenStreetMap y datos reales de elevación, para estimar qué porcentaje de la
población alcanza una zona segura antes de que llegue el tsunami y qué
sectores concentran el mayor riesgo. Corre miles de escenarios Monte Carlo
(reacción de la gente, movilidad reducida, calles bloqueadas, hora del día) y
compara una versión **secuencial** contra una **paralela** —procesos JVM
reales, comunicados por sockets, con memoria compartida real vía archivo
mapeado—, midiendo tiempo, speedup y eficiencia.

> Ver `CLAUDE.md` para la especificación original del curso, y
> `docs/guion_presentacion.md` para el guion de la exposición (5 min) y las
> respuestas preparadas a las preguntas típicas del profesor.

**Sitio de apoyo en vivo** (código fuente en `sitio/`, dos páginas enlazadas entre sí):
- **[cota30.vercel.app](https://cota30.vercel.app)** — resultados: mapa de riesgo,
  benchmark secuencial vs. paralelo.
- **[cota30.vercel.app/modelo.html](https://cota30.vercel.app/modelo.html)** ("Minuto Cero") —
  el problema, el modelo de agentes y la arquitectura de paralelización, pensado como apoyo
  visual para `docs/guion_presentacion.md`.

---

## 0. Por qué hay Python y Java en el mismo repo

El motor de simulación, paralelización, benchmark y visualización está
**100% en Java** (`java/src/tsunami/`), como corresponde a un curso dictado en
Java. El único resto de Python que queda es `tools/exportar_csv.py`: un
script de una sola función que convierte el grafo y las elevaciones de
Iquique (descargados una vez desde OpenStreetMap/OpenTopoData) a un formato
simple —CSV + binario— que Java lee sin ninguna dependencia externa.
Reimplementar el scraping de OSM en Java no aportaba nada a la nota de
paralelismo, así que se mantuvo donde ya estaba construido y probado.

## 1. Funcionalidades

- **Datos reales, offline después de la primera vez**: grafo peatonal de
  Iquique (OpenStreetMap) + elevación por nodo (OpenTopoData), exportados a
  `data/nodos.csv`, `data/aristas.csv` y `data/elevaciones.bin`.
- **Zona segura** = nodos con elevación ≥ 30 m.
- **Agentes**: nodo de origen (ponderado hacia el centro de día, más disperso
  de noche), velocidad de caminata, tiempo de reacción y movilidad reducida,
  generados aleatoriamente por escenario.
- **Monte Carlo**: cada escenario sortea su propio tiempo de reacción medio,
  % de movilidad reducida, % de calles bloqueadas por el sismo y hora del día.
- **Dos implementaciones del cálculo de rutas**:
  - *Ingenua*: un Dijkstra completo por agente (solo para comparar).
  - *Optimizada*: un único Dijkstra **multi-fuente** por escenario (la cola
    de prioridad se inicializa con todos los nodos seguros a distancia 0 a
    la vez), con el que cada agente consulta su distancia en O(1).
- **Simulación secuencial y paralela** del mismo modelo, con resultados
  **idénticos** entre ambas (ver sección 3).
- **Paralelismo real de sistema operativo**: un coordinador lanza `N`
  procesos JVM worker (`ProcessBuilder`), que se comunican por **sockets
  TCP** y comparten el arreglo de elevaciones vía un archivo **mapeado en
  memoria** (`FileChannel.map`) — sin copiarlo a cada proceso.
- **Benchmark**: tabla y gráficos de tiempo/speedup/eficiencia con 1, 2, 4 y
  8 procesos, además de un experimento de escalabilidad (tiempo vs. cantidad
  de agentes) y la comparación Dijkstra ingenuo vs. optimizado.
- **Visualización**: mapa de calor de riesgo por sector, histograma de
  tiempos de evacuación y gráficos de speedup/eficiencia/escalabilidad —
  todo con Java2D puro, sin librerías externas.
- **Demo de punta a punta en menos de 2 minutos** (`tsunami.Main`).

## 2. Conceptos de computación paralela y distribuida aplicados

Este proyecto es, ante todo, una excusa para aplicar y poder justificar en
voz alta los siguientes conceptos (todos implementados en
`java/src/tsunami/Coordinador.java`, `Worker.java` y `MemoriaCompartida.java`):

### Paralelismo de tareas (*task parallelism*) — Nivel 1
Los escenarios Monte Carlo son **embarazosamente paralelos** (*embarrassingly
parallel*): ningún escenario depende del resultado de otro. Un coordinador
lanza `N` procesos JVM worker con `ProcessBuilder` y les reparte bloques
contiguos de escenarios, sin ninguna coordinación entre ellos durante el
cálculo.

### Procesos vs. hilos (y por qué Java no tiene GIL)
Se usan **procesos** —JVMs separadas—, no hilos. A diferencia de Python, en
Java los hilos sí paralelizan CPU real (no existe un Global Interpreter
Lock): con `ExecutorService`/`ForkJoinPool` se habría obtenido paralelismo
igual de válido, probablemente con menos overhead. Elegir procesos acá fue
una decisión **deliberada**, no una necesidad del lenguaje: demuestra
paralelismo real a nivel de sistema operativo (PIDs separados, memoria
independiente salvo lo explícitamente compartido) y se acerca al componente
*distribuida* del curso — coordinador y workers hablan por sockets, el mismo
patrón que usaría MPI entre varias máquinas.

### Comunicación por sockets
Coordinador y workers se comunican con un protocolo de texto propio sobre
TCP (`Protocolo.java`): un pedido de trabajo (rango de escenarios) y **una
sola respuesta agregada por worker** — no una por escenario, para no saturar
el socket con miles de mensajes.

### Reducción — Nivel 2
Cada worker procesa su bloque completo de escenarios y devuelve un resultado
parcial (conteos, grilla espacial, histograma de tiempos). El coordinador los
combina en un único resultado agregado — una **reducción** clásica, análoga
a un `MPI_Reduce`/`gather` en un entorno distribuido.

### Memoria compartida real — Nivel 3
El arreglo de elevaciones vive en un archivo (`elevaciones.bin`) mapeado en
memoria con `FileChannel.map(MapMode.READ_ONLY, ...)`: cada proceso worker lo
**adjunta** directamente, sin copiarlo a su propio heap — memoria compartida
real a nivel de sistema operativo, el equivalente directo de
`multiprocessing.shared_memory` en Python. Además, el grafo completo
(nodos/aristas) se parsea **una sola vez por proceso**, al arrancar el
worker, no una vez por escenario.

### Determinismo con semillas independientes
Cada escenario recibe su propia semilla, derivada de una función determinista
tipo SplitMix64 (`Semillas.semilla(masterSeed, índice)`) — equivalente a
`np.random.SeedSequence(MASTER_SEED).spawn(n)` de numpy. Esto garantiza que
el escenario *i* genera exactamente los mismos agentes sin importar qué
worker lo procese ni en qué orden termine — secuencial y paralelo dan **el
mismo resultado numérico**, solo cambia el tiempo de ejecución.

### Speedup, eficiencia y Ley de Amdahl
`tsunami.Benchmark` mide el tiempo con 1, 2, 4 y 8 procesos y calcula
`speedup = T₁/Tₚ` y `eficiencia = speedup/p`. El speedup real queda por debajo
del ideal y la eficiencia cae a medida que crecen los procesos — el
comportamiento esperado según la **Ley de Amdahl**: hay una fracción del
trabajo que no se paraleliza (lanzar cada JVM, cargar el grafo en cada una,
combinar resultados), y esa fracción fija pesa relativamente más cuantos más
procesos se agregan. Ver los números reales en la sección 3.

### El verdadero cuello de botella: el algoritmo, no los núcleos
La optimización que más impacta no es la paralelización, sino **cambiar el
algoritmo**: un Dijkstra completo por agente vs. un único Dijkstra
multi-fuente por escenario difieren en más de dos órdenes de magnitud, y esa
brecha crece linealmente con la cantidad de agentes (sección 3). Es la
lección más importante del proyecto: paralelizar un mal algoritmo sigue
siendo un mal algoritmo, solo que repartido entre más procesos.

### De una máquina a un clúster (extensión conceptual, no implementada)
La arquitectura coordinador/worker por sockets **ya es** el patrón que usaría
un sistema distribuido real. El archivo mapeado en memoria solo funciona
dentro de una misma máquina: en un clúster, cada nodo necesitaría su propia
copia local de `elevaciones.bin` (ya se distribuye como archivo, así que es
solo copiarlo, no un cambio de diseño). Habría que reemplazar `127.0.0.1` por
las IPs reales de cada nodo y manejar fallos de red que en `localhost`
simplemente no ocurren. La lógica de cada escenario no cambiaría en absoluto.

## 3. Resultados de referencia

Grafo real de Iquique: 1766 nodos, 4694 aristas, 1086 nodos en zona segura
(cota ≥ 30 m). Máquina de referencia: 12 núcleos, OpenJDK 25.

**Benchmark** con 60 000 escenarios × 5000 agentes (`tsunami.Benchmark`):

| Procesos | Tiempo (s) | Speedup | Eficiencia |
|---|---|---|---|
| 1 | 79.79 | 1.00 | 1.00 |
| 2 | 43.95 | 1.82 | 0.91 |
| 4 | 24.22 | 3.29 | 0.82 |
| 8 | 16.08 | 4.96 | 0.62 |

El `% no alcanzó zona segura` es idéntico en las cuatro filas (misma semilla
maestra): confirma que paralelizar no cambia el resultado, solo el tiempo.

**Escalabilidad** (500 a 8000 agentes por escenario, 8 procesos): el tiempo
se mantiene entre 6 y 13 segundos sin tendencia clara — el costo por agente
es insignificante frente al Dijkstra multi-fuente del escenario y el
overhead de lanzar/conectar los procesos JVM.

**Dijkstra ingenuo (por agente) vs. multi-fuente (por escenario)**, con 5000
agentes: **~0.54 s vs. 0.003 s** (~190× más rápido), y la brecha crece
linealmente con la cantidad de agentes.

**Demo completa** (`tsunami.Main`, 60 000 escenarios × 5000 agentes): **~99
segundos** de punta a punta (speedup 4.12x con 8 procesos), muy por debajo
del límite de 5 minutos.

Nota: lanzar 8 procesos JVM por separado en esta máquina (Windows) cuesta,
medido aparte, entre 5 y 9 segundos de overhead fijo — por eso el workload de
referencia es grande (60 000 escenarios): con cargas chicas ese costo fijo
domina y el "speedup" puede incluso ser negativo (se midió explícitamente).

## 4. Cómo levantar el proyecto

### Requisitos
JDK 17+ (probado en OpenJDK 25) — sin Maven ni Gradle, solo `javac`/`java`.
Python 3.10+ solo si necesitas regenerar los datos de Iquique desde cero
(`tools/exportar_csv.py` reusa `src/grafo.py`, que requiere `osmnx`,
`networkx` y `numpy` — ver `requirements.txt`).

### Paso 1 — Preparar los datos (una sola vez)

Si `data/nodos.csv`, `data/aristas.csv` y `data/elevaciones.bin` no existen
todavía, pero sí existe el grafo ya descargado (`data/iquique.graphml` +
`data/elevaciones.npy`):

```bash
python -m tools.exportar_csv
```

Si no existe nada aún (primera vez, requiere internet):

```bash
pip install -r requirements.txt
python -m src.grafo          # descarga grafo + elevaciones (tarda unos minutos)
python -m tools.exportar_csv # exporta a CSV/binario para Java
```

### Paso 2 — Compilar

```powershell
java/build.ps1
```

(o `java/build.sh` en Linux/Mac). Compila todo `java/src/tsunami/*.java` a
`java/out/` con `javac` puro.

### Paso 3 — Demo rápida (< 2 minutos)

```powershell
java/run_main.ps1
```

Corre la misma simulación Monte Carlo en secuencial y en paralelo (procesos
JVM reales), imprime tiempo/speedup/eficiencia, valida que ambos resultados
son idénticos (misma semilla maestra) y genera `data/mapa_calor_java.png` y
`data/histograma_tiempos_java.png`.

### Paso 4 — Benchmark completo (tabla 1/2/4/8 procesos + gráficos)

```powershell
java/run_benchmark.ps1
```

Genera `data/benchmark_java.csv`, `data/speedup_java.png`,
`data/eficiencia_java.png`, `data/escalabilidad_java.png` y
`data/naive_vs_optimizado_java.csv`. Puede tardar unos minutos — pensado
para correrse antes de la clase, no en vivo.

### Prueba rápida sin datos reales

```powershell
java -cp java/out tsunami.PruebaSintetica ruta/a/un/grafo/sintetico
```

Valida Dijkstra multi-fuente, agentes y determinismo contra un grafo de
juguete, sin depender de `data/`.

## 5. Estructura del proyecto

```
├── CLAUDE.md                   # especificación original del proyecto
├── docs/
│   ├── guion_presentacion.md    # guion completo (5 min, con demo en vivo) + preguntas del profesor
│   └── guion_minuto_cero.md     # guion alterno (< 5 min) enfocado solo en problema/modelo/paralelización
├── sitio/                      # páginas estáticas (Cota 30 + Minuto Cero), desplegadas en Vercel
├── data/                       # grafo, elevaciones y resultados (se genera, no se versiona el cache)
├── tools/
│   └── exportar_csv.py         # único resto de Python: exporta data/ a CSV/binario para Java
├── java/
│   ├── build.ps1 / build.sh    # compila con javac puro (sin Maven/Gradle)
│   ├── run_main.ps1 / .sh
│   ├── run_benchmark.ps1 / .sh
│   └── src/tsunami/
│       ├── Grafo.java          # CSR + Dijkstra multi-fuente + elevación vía memoria compartida
│       ├── Agentes.java        # generación de agentes por escenario
│       ├── Simulacion.java     # lógica de un escenario (rápida y naive)
│       ├── Semillas.java       # SplitMix64: semillas deterministas por escenario
│       ├── MemoriaCompartida.java  # mapea elevaciones.bin (FileChannel.map)
│       ├── Protocolo.java      # protocolo de texto coordinador <-> worker
│       ├── Secuencial.java     # línea base, un solo proceso
│       ├── Coordinador.java    # lanza workers, reparte escenarios, reduce
│       ├── Worker.java         # un proceso JVM: carga el grafo, procesa su bloque
│       ├── Benchmark.java      # tabla de speedup/eficiencia, escalabilidad, naive vs. optimizado
│       ├── Graficos.java       # utilidades Java2D (líneas, barras, color ramp)
│       ├── Visualizacion.java  # mapa de calor, histograma, gráficos
│       ├── Main.java           # demo < 2 min
│       └── PruebaSintetica.java # validación rápida con un grafo de juguete
└── src/
    ├── __init__.py
    └── grafo.py                 # descarga/carga del grafo OSM + elevaciones (usado solo por tools/exportar_csv.py)
```

> **Nota:** la implementación Python original (agentes, simulación,
> paralelo, benchmark, visualización, `main.py`, el notebook) ya no está en
> el repo — el motor vigente es la versión Java de `java/src/tsunami/`. Se
> conserva `src/grafo.py` únicamente porque `tools/exportar_csv.py` lo reusa
> para no tener que volver a descargar el grafo/elevaciones desde cero.

## 6. Notas

- Es un modelo simplificado con fines educativos, no una herramienta oficial
  de planificación (los planes reales los hacen SHOA y SENAPRED).
- La ponderación de orígenes de agentes (centro de día / disperso de noche) es
  una aproximación: no se usaron datos reales de densidad poblacional por
  manzana.
- No se modela congestión de calles (capacidad máxima por tramo) — queda
  documentada en `CLAUDE.md` como extensión de fase 2.
- La animación paso a paso de la versión Python (agentes en chunks dentro de
  un escenario) no se portó a Java en esta iteración: quedó fuera de alcance
  junto con la animación misma.
