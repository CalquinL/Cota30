# Guion de presentación (5 minutos) y preguntas del profesor

Basado en las secciones 10 y 11 de `CLAUDE.md`, con los números reales de la
**versión Java** del proyecto, corrida contra datos de Iquique (1766 nodos,
4694 aristas, 1086 nodos en zona segura; benchmark en una máquina de 12
núcleos). Reemplaza estos números por los de tu propia corrida antes de
presentar (`java/run_benchmark.ps1` y `java/run_main.ps1` los regeneran).

El curso se dictó en Java, así que todo el motor de simulación y
paralelización está en `java/src/tsunami/`; el único resto de Python que
queda es `tools/exportar_csv.py`, que convierte el grafo+elevaciones ya
descargados a un formato simple (CSV + binario) que Java lee sin ninguna
dependencia.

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
> Corremos esto como Monte Carlo: miles de escenarios donde varían
> aleatoriamente el tiempo de reacción promedio, el % de movilidad reducida,
> el % de calles bloqueadas por el sismo y la hora del día."

### (1:15–2:15) Paralelización
> "Antes de hablar de procesos, la optimización más importante del proyecto
> no es paralelizar: es *cómo* calculamos la ruta de cada agente. Un Dijkstra
> por agente, con 5000 agentes, tarda **0.46 segundos**. Nosotros calculamos,
> una sola vez por escenario, un Dijkstra *multi-fuente* — inicializando la
> cola de prioridad con todos los nodos seguros a distancia 0 a la vez—:
> mismo resultado en **0.002 segundos**, unas 250 veces más rápido. Esa es la
> diferencia entre un algoritmo que escala y uno que no.
>
> Sobre esa base, paralelizamos lanzando **procesos JVM reales** —no hilos—:
> 1. **Tareas**: un coordinador reparte los escenarios en bloques contiguos
>    entre `N` procesos worker, cada uno una JVM independiente lanzada con
>    `ProcessBuilder`.
> 2. **Comunicación**: coordinador y workers hablan por **sockets TCP** con
>    un protocolo de texto propio — un pedido de trabajo, una respuesta
>    agregada por worker.
> 3. **Reducción**: cada worker procesa su bloque completo y devuelve un solo
>    resultado parcial (conteos, grilla espacial, histograma); el coordinador
>    los combina.
> 4. **Memoria compartida real**: el arreglo de elevaciones vive en un
>    archivo mapeado en memoria (`FileChannel.map`, `MappedByteBuffer`) — el
>    equivalente exacto, a nivel de sistema operativo, de
>    `multiprocessing.shared_memory` en Python.
>
> Un detalle importante para la defensa: Java **no tiene** el equivalente al
> GIL de Python — los hilos sí paralelizan CPU real acá. Usar procesos
> separados fue una decisión deliberada, no una necesidad del lenguaje: para
> demostrar paralelismo real a nivel de sistema operativo y acercarnos al
> componente *distribuida* del curso (el mismo patrón —reparto de semillas,
> cómputo independiente, reducción— es exactamente el que usaría MPI en un
> clúster)."

### (2:15–3:45) Demo en vivo
Correr `java -cp java/out tsunami.Main` (o `java/run_main.ps1`) en vivo
(mientras habla, ~100 segundos de ejecución real):
> "Esto corre ahora mismo: 60.000 escenarios de 5000 agentes cada uno, primero
> en secuencial, después en paralelo con procesos JVM reales —se van a ver
> varios `java.exe` nuevos en el Administrador de tareas—, con la misma
> semilla maestra en ambos casos."

Señalar en la salida:
- Tiempo secuencial vs. paralelo.
- La línea `resultado idéntico secuencial vs paralelo: true` — paralelizar
  no cambia el resultado, solo el tiempo.
- Los logs de cada worker (`[worker N] pid=... grafo cargado en ...`) —
  evidencia visible de que son procesos del sistema operativo reales, no hilos.
- El mapa de calor y el histograma que se generan al final.

### (3:45–4:45) Resultados
Mostrar la tabla y los gráficos de `java -cp java/out tsunami.Benchmark`:

| Procesos | Tiempo (s) | Speedup | Eficiencia |
|---|---|---|---|
| 1 | 78.09 | 1.00 | 1.00 |
| 2 | 41.95 | 1.86 | 0.93 |
| 4 | 25.90 | 3.02 | 0.75 |
| 8 | 16.12 | 4.84 | 0.61 |

> "El speedup crece pero no linealmente, y la eficiencia cae de 1.0 a 0.61 con
> 8 procesos. Ley de Amdahl: hay una parte fija —lanzar cada JVM, cargar el
> grafo en cada una, conectar por socket, combinar resultados— que no se
> paraleliza y que pesa más cuantos más procesos agregamos. En esta máquina,
> lanzar 8 JVMs de Java por separado toma entre 5 y 9 segundos de overhead
> fijo, medido aparte: el workload tiene que ser lo bastante grande para que
> valga la pena pagar ese costo."

Mostrar el mapa de calor: sectores con mayor probabilidad de no alcanzar zona
segura, concentrados en la franja costera angosta (idéntico patrón geográfico
al de la versión Python original — valida que el modelo se portó bien).

### (4:45–5:00) Conclusiones
> "El cuello de procesos no era la cantidad de núcleos, era el algoritmo: el
> precálculo multi-fuente importa muchísimo más que paralelizar — 250 veces
> más rápido antes de tocar un solo proceso extra. Con eso resuelto, 8
> procesos JVM nos dan 4.8x de mejora real, sin cambiar el resultado, usando
> procesos del sistema operativo y memoria compartida real, no hilos. Es un
> modelo simplificado con fines educativos —no reemplaza la planificación
> oficial de SHOA/SENAPRED— pero muestra bien dónde está el riesgo y por qué
> la computación paralela y distribuida importa para correr miles de
> escenarios en segundos en vez de horas."

---

## 2. Preguntas esperadas del profesor y respuestas preparadas

### ¿Por qué usaron procesos y no hilos, si Java no tiene GIL?
A diferencia de Python, en Java los hilos sí paralelizan CPU real: con
`ExecutorService`/`ForkJoinPool` habríamos obtenido paralelismo igual de
válido, probablemente con menos overhead (sin costo de lanzar JVMs). Elegimos
procesos a propósito, no por necesidad del lenguaje: para demostrar
paralelismo a nivel de **sistema operativo** (PIDs separados, memoria
independiente salvo lo explícitamente compartido) y acercarnos al componente
*distribuida* del curso — el mismo patrón coordinador/worker por sockets que
usaríamos con MPI en varias máquinas. Es una decisión pedagógica, documentada
como tal.

### ¿Qué parte del programa sigue siendo secuencial y cómo afecta el speedup?
Quedan secuenciales: lanzar cada proceso JVM (`ProcessBuilder`), que cada
worker cargue el grafo desde CSV y mapee el archivo de elevaciones antes de
poder procesar su primer escenario, la conexión por socket, y la reducción
final en el coordinador. Con los datos observados (speedup 1.86x/3.02x/4.84x
en 2/4/8 procesos), la Ley de Amdahl implica una fracción secuencial efectiva
de aproximadamente 7.5–11% — más baja que en la versión Python (~15–21%) a
pesar de que lanzar una JVM es más caro en términos absolutos que importar
módulos de Python: el workload de referencia en Java es más grande (78 s vs.
43 s), así que ese costo fijo pesa proporcionalmente menos.

### ¿Cómo evitaron condiciones de carrera o copias innecesarias de datos?
No hay condiciones de carrera porque cada escenario es independiente y cada
worker es un **proceso del sistema operativo separado** (no comparten memoria
salvo lo explícito): ningún worker lee ni escribe estado de otro, y los
resultados solo se combinan al final, en el coordinador, después de que todos
responden. Para evitar copiar datos grandes:
- El grafo (CSV de nodos/aristas) se carga **una vez por proceso**, al
  arrancar el worker — antes incluso de conectarse al coordinador — no una
  vez por escenario.
- El arreglo de elevaciones se comparte vía un archivo mapeado en memoria
  (`FileChannel.map(MapMode.READ_ONLY, ...)`): cada worker lo adjunta sin
  copiarlo a su propio heap — memoria compartida real entre procesos, el
  mismo mecanismo (a nivel de sistema operativo) que usa
  `multiprocessing.shared_memory` en Python.
- El protocolo de red manda un pedido y **una sola respuesta agregada por
  worker** (no una por escenario), para no saturar el socket.

### ¿Cómo repartieron el trabajo y cómo balancearon la carga?
Bloques contiguos y estáticos: `nEscenarios / nProcesos`, con el resto
repartido entre los primeros workers (`k < resto` reciben uno extra). A
diferencia del `chunksize` dinámico de `ProcessPoolExecutor.map` en Python
(donde un worker libre puede tomar más chunks), acá cada worker recibe **todo
su bloque de una vez** por simplicidad del protocolo — una limitación
consciente: si algún escenario fuera mucho más caro que otros, un reparto
estático podría desbalancear la carga. Como todos los escenarios tienen un
costo similar (mismo número de agentes, Dijkstra sobre el mismo grafo), no
hace falta balanceo más sofisticado.

### ¿Qué pasa si aumentan agentes o escenarios? ¿Escala bien?
Escala bien con la cantidad de **escenarios**: son tareas independientes, así
que más escenarios se reparten entre los mismos procesos (más trabajo por
worker, mismo overhead fijo de lanzarlos). El tiempo casi no cambia al variar
los **agentes por escenario** (probado de 500 a 8000 agentes, tiempos entre 6
y 11 segundos, con ruido): el costo por agente es una fracción muy pequeña
frente al Dijkstra multi-fuente del escenario y el overhead de lanzar/conectar
los procesos. Con órdenes de magnitud más agentes, ese costo por agente
eventualmente empezaría a dominar (se ve, de hecho, en la comparación
naive-vs-optimizado: el naive sí escala linealmente con la cantidad de
agentes, porque ahí el costo por agente —un Dijkstra completo— es enorme).

### ¿Cómo validaron que el resultado paralelo es igual al secuencial?
Cada escenario usa su propia semilla, derivada de una función determinista
tipo SplitMix64 — `semilla(masterSeed, índice)` — equivalente a
`np.random.SeedSequence(MASTER_SEED).spawn(n)` de numpy: el escenario *i*
genera exactamente los mismos agentes sin importar qué worker lo procese ni
en qué orden termine. En la corrida real, el `% que no alcanzó zona segura`
fue idéntico (~50.05%) en las cuatro filas de la tabla (1, 2, 4 y 8 procesos),
y tanto `Main` como la suite de benchmark comparan explícitamente el conteo
agregado secuencial vs. paralelo en cada ejecución.

### ¿Cómo cambiaría la solución en un clúster real (varias máquinas)?
Menos de lo que parece: la arquitectura coordinador/worker por sockets **ya
es** el patrón que usaría un sistema distribuido real. Para pasar de
"procesos en una máquina" a "procesos en varias máquinas" habría que: (1)
reemplazar `127.0.0.1` por las IPs reales de cada nodo al lanzar los workers,
(2) el archivo mapeado en memoria (`MemoriaCompartida`) **no** funciona entre
máquinas distintas — cada nodo necesitaría su propia copia local de
`elevaciones.bin` (ya se distribuye como archivo, así que esto es solo
copiarlo a cada máquina, no un cambio de diseño), y (3) manejar fallos de red
que en `localhost` simplemente no ocurren (timeouts, reintentos). La lógica
de cada escenario (Dijkstra multi-fuente) no cambiaría en absoluto.

---

## 3. Checklist rápido antes de presentar

- [ ] Correr `java/run_benchmark.ps1` la noche antes (no en vivo) y tener
      `data/speedup_java.png`, `data/eficiencia_java.png` y
      `data/benchmark_java.csv` listos.
- [ ] Verificar que `data/nodos.csv`, `data/aristas.csv` y
      `data/elevaciones.bin` ya existen (`python -m tools.exportar_csv`; no
      depender de internet el día de la demo).
- [ ] Probar `java/run_main.ps1` una vez antes, cronometrar que dé bajo 2 min.
- [ ] Tener `data/mapa_calor_java.png` generado por si la demo en vivo falla
      (plan B sin dependencia de hardware/red del salón).
- [ ] Verificar que el JDK instalado en el equipo de la demo coincide (o es
      compatible) con el usado para compilar — si no, correr
      `java/build.ps1` ahí mismo antes de la clase.
