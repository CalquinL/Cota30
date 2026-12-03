# Simulación paralela de evacuación por tsunami — Iquique

## 👤 Autores
Lucas Calquín, Martín Riquelme — Estudiantes de Ing. Civil en Computación e Informática, Universidad Mayor

Proyecto final de Computación Paralela y Distribuida. Simula la evacuación de
miles de personas (agentes) en una ciudad costera real de Chile (Iquique)
tras un terremoto, usando la red de calles de OpenStreetMap y datos reales de
elevación, para estimar qué porcentaje de la población alcanza una zona
segura antes de que llegue el tsunami y qué sectores concentran el mayor
riesgo. Corre cientos de escenarios Monte Carlo (reacción de la gente,
movilidad reducida, calles bloqueadas, hora del día) y compara una versión
**secuencial** contra una **paralela** con varias técnicas de paralelización,
midiendo tiempo, speedup y eficiencia.

> Ver `CLAUDE.md` para la especificación original del curso, y
> `docs/guion_presentacion.md` para el guion de la exposición (5 min) y las
> respuestas preparadas a las preguntas típicas del profesor.

**Panel de resultados en vivo:** **[cota30.vercel.app](https://cota30.vercel.app)**
(mapa de riesgo, benchmark secuencial vs. paralelo y animación; código fuente
de la página en `sitio/`).

---

## 1. Funcionalidades

- **Datos reales, offline después de la primera vez**: descarga el grafo
  peatonal de Iquique desde OpenStreetMap (`osmnx`) y la elevación de cada
  nodo desde la API pública de OpenTopoData; todo se cachea en `data/` para
  que el resto del proyecto corra sin internet (con un modelo sintético de
  respaldo si la API de elevación no responde).
- **Zona segura** = nodos con elevación ≥ 30 m (configurable).
- **Agentes**: nodo de origen (ponderado hacia el centro de día, más disperso
  de noche), velocidad de caminata, tiempo de reacción y movilidad reducida,
  generados aleatoriamente por escenario.
- **Monte Carlo**: cada escenario sortea su propio tiempo de reacción medio,
  % de movilidad reducida, % de calles bloqueadas por el sismo y hora del día.
- **Dos implementaciones del cálculo de rutas**:
  - *Ingenua*: un Dijkstra por agente (solo para comparar, muy lenta).
  - *Optimizada*: un único Dijkstra **multi-fuente** por escenario (desde un
    nodo virtual conectado a todos los nodos seguros), con el que cada agente
    consulta su distancia en O(1).
- **Simulación secuencial y paralela** del mismo modelo, con resultados
  **idénticos** entre ambas (ver sección 3).
- **Benchmark**: tabla y gráficos de tiempo/speedup/eficiencia con 1, 2, 4 y
  8 procesos, además de un experimento de escalabilidad (tiempo vs. cantidad
  de agentes) y la comparación Dijkstra ingenuo vs. optimizado.
- **Visualización**: mapa de calor de riesgo por sector, histograma de
  tiempos de evacuación y animación GIF de un escenario.
- **Demo de punta a punta en menos de 5 minutos** (`main.py`).

## 2. Conceptos de computación paralela y distribuida aplicados

Este proyecto es, ante todo, una excusa para aplicar y poder justificar en
voz alta los siguientes conceptos (todos implementados en `src/paralelo.py`):

### Paralelismo de tareas (*task parallelism*) — Nivel 1
Los escenarios Monte Carlo son **embarazosamente paralelos** (*embarrassingly
parallel*): ningún escenario depende del resultado de otro, así que se
reparten entre procesos con `concurrent.futures.ProcessPoolExecutor` sin
ninguna coordinación entre ellos durante el cálculo.

### Procesos vs. hilos (GIL)
Se usan **procesos**, no hilos. El trabajo es intensivo en CPU (Dijkstra,
arreglos de numpy), y en CPython el *Global Interpreter Lock* (GIL) impide
que dos hilos ejecuten bytecode Python en paralelo real — con hilos, el
cálculo seguiría siendo esencialmente secuencial. Los procesos tienen su
propio intérprete y su propia memoria, así que sí aprovechan varios núcleos;
el costo es que no comparten memoria por defecto (de ahí el punto siguiente).

### Paralelismo de datos (*data parallelism*) — Nivel 2
Para un único escenario grande (por ejemplo, para generar la animación), los
**agentes** se parten en *chunks* entre procesos: cada worker calcula la
trayectoria de su porción de agentes de forma independiente del resto.

### Reducción — Nivel 3
Cada proceso devuelve un resultado parcial (conteos de éxito/fracaso por
celda de una grilla espacial, tiempos de llegada, o un tramo de trayectorias).
El proceso principal los combina en un único resultado agregado — una
**reducción** clásica, análoga a un `MPI_Reduce`/`gather` en un entorno
distribuido.

### Memoria compartida — Nivel 4
El arreglo de elevaciones se publica una sola vez en
`multiprocessing.shared_memory` y cada worker lo **adjunta** (no lo copia) en
su inicializador. Además, el grafo completo se carga **una sola vez por
proceso** (no una vez por tarea ni se pasa por la cola de trabajo del Pool),
evitando tanto la copia repetida de datos grandes como el costo de volver a
importar librerías pesadas en cada tarea.

### Determinismo con semillas independientes
Cada escenario recibe su propia semilla aleatoria, derivada de una única
`np.random.SeedSequence(MASTER_SEED).spawn(n_escenarios)`. Esto garantiza que
el escenario *i* genera exactamente los mismos agentes sin importar en qué
proceso corra ni en qué orden termine — la versión secuencial y la paralela
dan **el mismo resultado numérico**, solo cambia el tiempo de ejecución.

### Speedup, eficiencia y Ley de Amdahl
`src/benchmark.py` mide el tiempo con 1, 2, 4 y 8 procesos y calcula
`speedup = T₁/Tₚ` y `eficiencia = speedup/p`. El speedup real queda por debajo
del ideal y la eficiencia cae a medida que crecen los procesos — el
comportamiento esperado según la **Ley de Amdahl**: hay una fracción del
trabajo que no se paraleliza (cargar datos, levantar los procesos, combinar
resultados), y esa fracción fija pesa relativamente más cuantos más procesos
se agregan. Ver los números reales en la sección 3.

### El verdadero cuello de botella: el algoritmo, no los núcleos
La optimización que más impacta no es la paralelización, sino **cambiar el
algoritmo**: un Dijkstra por agente vs. un único Dijkstra multi-fuente por
escenario difieren en **cinco órdenes de magnitud** (sección 3). Es la
lección más importante del proyecto: paralelizar un mal algoritmo sigue
siendo un mal algoritmo, solo que repartido entre más núcleos.

### De un nodo a un clúster (extensión conceptual, no implementada)
`multiprocessing.shared_memory` solo funciona dentro de una misma máquina. En
un clúster, el equivalente sería repartir la lista de semillas con un
`scatter` de MPI (`mpi4py`) entre *ranks*, tener el grafo disponible en cada
nodo (broadcast al inicio o filesystem compartido) y combinar resultados con
`reduce`/`gather` en vez de una reducción local en Python. La lógica de cada
escenario no cambiaría — solo el mecanismo de reparto y comunicación.

## 3. Resultados de referencia

Grafo real de Iquique: 1766 nodos, 4694 aristas, 1086 nodos en zona segura
(cota ≥ 30 m). Máquina de referencia: 12 núcleos.

**Benchmark** con 1500 escenarios × 5000 agentes (`python -m src.benchmark`):

| Procesos | Tiempo (s) | Speedup | Eficiencia |
|---|---|---|---|
| 1 | 43.24 | 1.00 | 1.00 |
| 2 | 24.88 | 1.74 | 0.87 |
| 4 | 16.52 | 2.62 | 0.65 |
| 8 | 13.49 | 3.21 | 0.40 |

El `% no alcanzó zona segura` es idéntico en las cuatro filas (misma semilla
maestra): confirma que paralelizar no cambia el resultado, solo el tiempo.

**Escalabilidad** (500 a 8000 agentes por escenario, 8 procesos): el tiempo se
mantiene entre 9.6 y 10.9 segundos — casi no varía, porque el cálculo por
agente está vectorizado con numpy y es insignificante frente al costo del
Dijkstra por escenario y el overhead de multiprocessing.

**Dijkstra ingenuo (por agente) vs. multi-fuente (por escenario)**, con 200
agentes: **1911 s vs. 0.017 s**.

**Demo completa** (`python main.py`, 2000 escenarios × 5000 agentes): **~80
segundos** de punta a punta, muy por debajo del límite de 5 minutos.

## 4. Cómo levantar el proyecto

### Requisitos
Python 3.10+ (probado en 3.13) y los paquetes de `requirements.txt`
(`osmnx`, `networkx`, `numpy`, `pandas`, `matplotlib`, `folium`, `tqdm`).
`shared_memory` y `ProcessPoolExecutor` son parte de la librería estándar.

```bash
pip install -r requirements.txt
```

### Paso 1 — Preparar los datos (una sola vez, requiere internet)

Descarga el grafo peatonal de Iquique desde OpenStreetMap y las elevaciones
desde la API pública de OpenTopoData, y los guarda en `data/` para que el
resto del proyecto funcione offline:

```bash
python -m src.grafo
```

Tarda algunos minutos (la API de elevación tiene un límite de ~1 request/seg).
Si no hay internet ese día, usa un modelo sintético de respaldo y avisa por
consola — la demo nunca se cae por falta de conectividad.

### Paso 2 — Demo rápida (< 5 minutos)

```bash
python main.py
```

Corre la misma simulación Monte Carlo en secuencial y en paralelo, imprime
tiempo/speedup/eficiencia, valida que ambos resultados son idénticos (misma
semilla maestra) y genera `data/mapa_calor.png` y `data/histograma_tiempos.png`.

### Paso 3 — Benchmark completo (tabla 1/2/4/8 procesos + gráficos)

```bash
python -m src.benchmark
```

Genera `data/benchmark.csv`, `data/speedup.png`, `data/eficiencia.png`,
`data/escalabilidad.png` y `data/naive_vs_optimizado.csv`. Puede tardar un
par de minutos — pensado para correrse antes de la clase, no en vivo.

### Paso 4 (opcional) — Animación de un escenario

```python
from src.grafo import cargar_datos
from src.paralelo import simular_agentes_por_chunks
from src.visualizacion import animar_escenario

G, G_osmnx, elevaciones, nodos_seguros = cargar_datos()
resultado = simular_agentes_por_chunks("data", G, nodos_seguros, seed=1, n_agentes=400)
animar_escenario(resultado, G_osmnx=G_osmnx)
```

También disponible paso a paso en `notebooks/demo.ipynb`.

## 5. Estructura del proyecto

```
├── CLAUDE.md             # especificación original del proyecto
├── docs/
│   └── guion_presentacion.md  # guion de la exposición + preguntas del profesor
├── data/                 # grafo, elevaciones y resultados (se genera, no se versiona el cache)
├── src/
│   ├── grafo.py          # descarga/carga grafo OSM + elevaciones + zona segura + Dijkstra multi-fuente
│   ├── agentes.py        # generación de agentes por escenario
│   ├── simulacion.py     # lógica de un escenario (rápida vectorizada y detallada paso a paso)
│   ├── paralelo.py       # Pool de escenarios + chunks de agentes + shared_memory + reducción
│   ├── benchmark.py      # tabla de speedup/eficiencia y escalabilidad
│   └── visualizacion.py  # mapa de calor, histograma, animación
├── main.py               # demo < 5 min
└── notebooks/demo.ipynb
```

## 6. Notas

- Es un modelo simplificado con fines educativos, no una herramienta oficial
  de planificación (los planes reales los hacen SHOA y SENAPRED).
- La ponderación de orígenes de agentes (centro de día / disperso de noche) es
  una aproximación: no se usaron datos reales de densidad poblacional por
  manzana.
- No se modela congestión de calles (capacidad máxima por tramo) — queda
  documentada en `CLAUDE.md` como extensión de fase 2.
