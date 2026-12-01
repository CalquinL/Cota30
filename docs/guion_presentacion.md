# Guion de presentación (5 minutos) y preguntas del profesor

Basado en las secciones 10 y 11 de `CLAUDE.md`, con los números reales obtenidos
al correr el proyecto contra datos de Iquique (1766 nodos, 4694 aristas, 1086
nodos en zona segura; benchmark en una máquina de 12 núcleos). Reemplaza estos
números por los de tu propia corrida antes de presentar (`python -m src.benchmark`
y `python main.py` los regeneran).

---

## 1. Guion minuto a minuto

### (0:00–0:30) Problema
> "Chile es uno de los países con mayor riesgo sísmico y de tsunami del mundo.
> Después de un terremoto grande, la población costera tiene minutos —no
> horas— para llegar a una zona segura. Nuestro proyecto simula la evacuación
> de miles de personas en una ciudad real, Iquique, para estimar qué
> porcentaje de la población alcanza zona segura antes de que llegue la ola,
> y qué sectores quedan peor parados."

Mostrar una imagen o mapa de Iquique: ciudad angosta pegada a la costa, con un
cerro empinado muy cerca (por eso es un buen caso de estudio: la zona segura
está cerca pero el tiempo sigue siendo crítico).

### (0:30–1:15) Modelo
> "Descargamos el grafo peatonal real de Iquique desde OpenStreetMap —1766
> nodos, 4694 aristas— y la elevación de cada nodo desde una API pública.
> Definimos zona segura como todo nodo sobre cota 30 metros: en nuestros
> datos, 1086 de los 1766 nodos.
>
> Cada agente tiene un nodo de origen (ponderado hacia el centro de la ciudad
> de día, más disperso de noche), una velocidad de caminata, un tiempo de
> reacción antes de empezar a moverse, y puede o no tener movilidad reducida.
>
> Corremos esto como Monte Carlo: cientos de escenarios donde varían
> aleatoriamente el tiempo de reacción promedio, el % de movilidad reducida,
> el % de calles bloqueadas por el sismo y la hora del día."

### (1:15–2:15) Paralelización
> "Antes de hablar de procesos, la optimización más importante del proyecto
> no es paralelizar: es *cómo* calculamos la ruta de cada agente. El enfoque
> ingenuo —un Dijkstra por agente— con solo 200 agentes tarda **1911
> segundos**. Nosotros calculamos, una sola vez por escenario, un Dijkstra
> *multi-fuente* desde un nodo virtual conectado a todos los nodos seguros:
> mismo resultado en **0.017 segundos**. Esa es la diferencia entre un
> algoritmo que escala y uno que no.
>
> Sobre esa base, paralelizamos en cuatro niveles:
> 1. **Tareas**: los escenarios Monte Carlo son independientes entre sí
>    (embarrassingly parallel) — los repartimos con `ProcessPoolExecutor`.
> 2. **Datos**: para un escenario grande con animación, partimos los agentes
>    en chunks entre procesos.
> 3. **Reducción**: cada proceso devuelve un resumen (conteos por celda de
>    grilla, tiempos de llegada); el proceso principal los combina.
> 4. **Memoria compartida**: el arreglo de elevaciones se publica una sola
>    vez en `multiprocessing.shared_memory` y cada worker lo adjunta, en vez
>    de recibir una copia por tarea.
>
> Usamos procesos, no hilos, porque el trabajo es intensivo en CPU (Dijkstra,
> numpy) y el GIL de Python serializaría los hilos de todas formas."

### (2:15–3:45) Demo en vivo
Correr `python main.py` en vivo (mientras habla, ~80 segundos de ejecución real):
> "Esto corre ahora mismo: 2000 escenarios de 5000 agentes cada uno, primero
> en secuencial, después en paralelo con 8 procesos, con la misma semilla
> aleatoria en ambos casos."

Señalar en la salida:
- Tiempo secuencial vs. paralelo.
- La línea `resultado idéntico secuencial vs paralelo: True` — paralelizar
  no cambia el resultado, solo el tiempo.
- El mapa de calor y el histograma que se generan al final.

### (3:45–4:45) Resultados
Mostrar la tabla y los gráficos de `python -m src.benchmark`:

| Procesos | Tiempo (s) | Speedup | Eficiencia |
|---|---|---|---|
| 1 | 43.24 | 1.00 | 1.00 |
| 2 | 24.88 | 1.74 | 0.87 |
| 4 | 16.52 | 2.62 | 0.65 |
| 8 | 13.49 | 3.21 | 0.40 |

> "El speedup crece pero no linealmente, y la eficiencia cae de 1.0 a 0.40 con
> 8 procesos. Esto es exactamente lo que predice la Ley de Amdahl: hay una
> parte fija —cargar el grafo, crear los procesos, combinar resultados— que
> no se paraleliza y que empieza a pesar más cuanto más procesos agregamos."

Mostrar el mapa de calor: sectores con mayor probabilidad de no alcanzar zona
segura, concentrados en la franja costera angosta.

### (4:45–5:00) Conclusiones
> "El cuello de botella real no era la cantidad de núcleos, era el algoritmo:
> el precálculo multi-fuente importa muchísimo más que paralelizar. Con eso
> resuelto, 8 procesos nos dan 3.2x de mejora real y sin cambiar el
> resultado. Es un modelo simplificado con fines educativos —no reemplaza la
> planificación oficial de SHOA/SENAPRED— pero muestra bien dónde está el
> riesgo y por qué la computación paralela importa para correr cientos de
> escenarios en segundos en vez de horas."

---

## 2. Preguntas esperadas del profesor y respuestas preparadas

### ¿Por qué usaron procesos y no hilos?
El trabajo es intensivo en CPU (Dijkstra sobre el grafo, operaciones numpy
sobre arreglos de miles de agentes). En CPython, el GIL impide que dos hilos
ejecuten bytecode Python en paralelo real: con hilos, el cálculo seguiría
siendo esencialmente secuencial. `multiprocessing`/`ProcessPoolExecutor` usa
procesos con su propio intérprete, así que sí aprovechan múltiples núcleos.
El costo es que no comparten memoria por defecto (de ahí el uso explícito de
`shared_memory` para el arreglo de elevaciones).

### ¿Qué parte del programa sigue siendo secuencial y cómo afecta el speedup?
Quedan secuenciales: cargar el grafo y las elevaciones, crear el pool de
procesos (cada worker importa `networkx`/`numpy`/`pandas` y carga el grafo
desde disco antes de poder procesar su primera tarea), serializar/pasar los
resultados de vuelta al proceso principal, y la reducción final. Con los
datos observados (speedup 1.74x/2.62x/3.21x en 2/4/8 procesos), la Ley de
Amdahl implica una fracción secuencial efectiva de aproximadamente 15–21%.
Por eso la eficiencia cae de 0.87 (2 procesos) a 0.40 (8 procesos): el costo
fijo de arrancar el pool se reparte entre cada vez menos trabajo por proceso.

### ¿Cómo evitaron condiciones de carrera o copias innecesarias de datos?
No hay condiciones de carrera porque cada escenario es independiente: ningún
worker lee ni escribe estado de otro (embarrassingly parallel), y los
resultados solo se combinan al final, en el proceso principal, después de
que todos terminan. Para evitar copiar datos grandes en cada tarea:
- El grafo se carga **una vez por proceso** (en el `initializer` del Pool),
  no una vez por escenario ni se pasa por la cola de tareas.
- El arreglo de elevaciones se comparte vía `multiprocessing.shared_memory`
  en vez de copiarse a cada worker.
- Los workers cargan un pickle liviano del grafo (sin volver a importar
  `osmnx`, cuyo solo `import` toma ~4-5 segundos) en vez del `.graphml`
  original.

### ¿Cómo repartieron el trabajo y cómo balancearon la carga?
Los escenarios se reparten con `chunksize = max(1, n_escenarios / (procesos * 4))`:
suficientes chunks por proceso para que, si alguno termina antes, pueda tomar
más trabajo (balanceo dinámico básico de `ProcessPoolExecutor.map`), pero sin
que el chunk sea tan chico que el overhead de IPC domine. Como todos los
escenarios tienen un costo similar (mismo número de agentes, Dijkstra sobre
el mismo grafo), no hace falta balanceo de carga más sofisticado.

### ¿Qué pasa si aumentan agentes o escenarios? ¿Escala bien?
Escala bien con la cantidad de **escenarios**: son tareas independientes, así
que más escenarios simplemente se reparten entre los mismos procesos (más
trabajo por worker, mismo overhead fijo). Sorprendentemente, el tiempo casi
no cambia al variar los **agentes por escenario** (probado de 500 a 8000
agentes, tiempos entre 9.6 y 10.9 segundos): el cálculo por agente está
vectorizado con numpy y es extremadamente barato comparado con el Dijkstra
del escenario y el overhead de multiprocessing. Con órdenes de magnitud más
agentes, eventualmente ese costo por agente empezaría a dominar.

### ¿Cómo validaron que el resultado paralelo es igual al secuencial?
Cada escenario usa su propia semilla, derivada de una única
`np.random.SeedSequence(MASTER_SEED).spawn(n_escenarios)`. Esto garantiza que
el escenario *i* genera exactamente los mismos agentes y los mismos
parámetros sin importar en qué proceso corra ni en qué orden termine. En la
corrida real, el `% que no alcanzó zona segura` fue idéntico (50.11%) en las
cuatro filas de la tabla (1, 2, 4 y 8 procesos), y `main.py` compara
explícitamente el conteo agregado secuencial vs. paralelo en cada ejecución.

### ¿Cómo cambiaría la solución en un clúster con MPI?
`multiprocessing.shared_memory` solo funciona dentro de una misma máquina
(memoria física compartida), así que en un clúster cada nodo necesitaría su
propia copia del grafo (por ejemplo, broadcast del archivo al inicio con
`mpi4py` o leyéndolo de un filesystem compartido). La distribución de
escenarios pasaría de `ProcessPoolExecutor.map` a un `scatter` de la lista de
semillas entre ranks de MPI, y la reducción de resultados (conteos, grilla de
calor) se haría con `MPI.COMM_WORLD.reduce`/`gather` en vez de combinarlos en
un solo proceso local. La lógica de cada escenario (Dijkstra multi-fuente +
numpy) no cambiaría: solo el mecanismo de reparto y comunicación.

---

## 3. Checklist rápido antes de presentar

- [ ] Correr `python -m src.benchmark` la noche antes (no en vivo) y tener
      `data/speedup.png`, `data/eficiencia.png` y `data/benchmark.csv` listos.
- [ ] Verificar que `data/iquique.graphml`, `grafo_simple.pkl` y
      `elevaciones.npy` ya existen (no depender de internet el día de la demo).
- [ ] Probar `python main.py` una vez antes, cronometrar que dé bajo 90 s.
- [ ] Tener `data/mapa_calor.png` y `data/animacion.gif` generados por si la
      demo en vivo falla (plan B sin dependencia de hardware/red del salón).
