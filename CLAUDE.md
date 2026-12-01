# Proyecto Final – Computación Paralela y Distribuida
## Simulación paralela de evacuación por tsunami en una ciudad costera de Chile

> Este archivo describe la idea, los requisitos y el plan del proyecto. Sirve como contexto para desarrollar el código (por ejemplo con Claude Code) y como guía para la defensa ante el profesor.

---

## 1. Idea general

Chile es uno de los países con mayor riesgo sísmico y de tsunami del mundo. Tras un terremoto fuerte, la población costera tiene pocos minutos para llegar a una zona segura (por convención, sobre la **cota 30 m**).

El proyecto simula la evacuación de **miles de personas (agentes)** en una ciudad costera real, usando la red de calles de OpenStreetMap, y responde:

- ¿Qué porcentaje de la población llega a zona segura antes de que llegue la ola?
- ¿Qué sectores tienen los peores tiempos de evacuación?
- ¿Cómo cambia el resultado si hay calles bloqueadas, gente que reacciona tarde o personas con movilidad reducida?

Como cada escenario requiere simular muchos agentes y hay que correr **cientos de escenarios** (Monte Carlo), el problema es costoso y se beneficia mucho de la paralelización.

**Ciudad sugerida:** Iquique (alto riesgo, ciudad plana con cerro cercano). Alternativas: Valparaíso, Talcahuano, Viña del Mar.

---

## 2. Objetivos

**Objetivo general:** Diseñar e implementar un simulador paralelo de evacuación por tsunami y demostrar la mejora de rendimiento frente a la versión secuencial.

**Objetivos específicos:**
1. Construir el grafo peatonal de la ciudad y definir zonas seguras e inundables.
2. Implementar el modelo de agentes en versión **secuencial** (línea base).
3. Implementar la versión **paralela** con al menos dos técnicas distintas.
4. Medir tiempo, speedup y eficiencia con 1, 2, 4 y 8 núcleos.
5. Visualizar resultados (mapa de calor y animación) y explicarlos.

---

## 3. Modelo de simulación

### 3.1 Entorno
- Grafo peatonal obtenido con `osmnx` (`network_type="walk"`).
- Elevación de cada nodo (OpenTopoData / SRTM, o archivo precalculado y guardado en disco para no depender de internet en la demo).
- **Zona segura:** nodos con elevación ≥ 30 m.
- **Tiempo de llegada del tsunami:** parámetro (por defecto 20 minutos desde el sismo).

### 3.2 Agentes
Cada agente tiene:
| Atributo | Descripción |
|---|---|
| Nodo de origen | Aleatorio, ponderado por densidad (más peso en zonas céntricas/residenciales) |
| Velocidad | Distribución normal, ~1,0–1,6 m/s; menor para movilidad reducida |
| Tiempo de reacción | Distribución (0–10 min) antes de empezar a moverse |
| Destino | Nodo seguro más cercano por tiempo de viaje |

### 3.3 Reglas
- El agente calcula su ruta más corta hacia la zona segura (Dijkstra).
- Se mueve por las aristas según su velocidad.
- **Resultado por agente:** tiempo de llegada a zona segura, o "no alcanzó" si supera el tiempo de arribo de la ola.
- **Fase 2 (opcional, más difícil):** congestión, es decir, capacidad máxima por calle que reduce la velocidad al saturarse.

### 3.4 Escenarios Monte Carlo
Cada escenario varía aleatoriamente:
- Tiempo de reacción medio de la población.
- % de personas con movilidad reducida.
- Calles bloqueadas por el sismo (escombros, daño).
- Hora del día (distribución de población distinta: día vs. noche).

Se corren N escenarios (ej. 200–500) y se agregan: probabilidad de no alcanzar la zona segura por sector.

---

## 4. Estrategia de paralelización

Combinar al menos **dos niveles** (esto sube la complejidad técnica):

| Nivel | Técnica | Qué se paraleliza |
|---|---|---|
| 1. Paralelismo de tareas | `multiprocessing.Pool` / `ProcessPoolExecutor` | Escenarios Monte Carlo independientes |
| 2. Paralelismo de datos | Partición de agentes en bloques (chunks) por proceso | Cálculo de rutas y tiempos de miles de agentes dentro de un escenario |
| 3. Reducción | Agregación de resultados parciales | Combinar mapas de probabilidad de todos los procesos |
| 4. (Opcional) Memoria compartida | `multiprocessing.shared_memory` | Compartir el grafo/arreglos de elevación sin copiarlos a cada proceso |
| 5. (Opcional) Aceleración | `numba` (`@njit`) | Núcleo de cálculo de movimiento |

**Decisiones a poder justificar en la defensa:**
- Por qué los escenarios son *embarrassingly parallel* (no comparten estado).
- Cómo se evita copiar el grafo en cada proceso (inicializador del pool o memoria compartida).
- Cómo se elige el tamaño de chunk (balance de carga vs. overhead de comunicación).
- Por qué el speedup no es lineal (ley de Amdahl, overhead de serialización, parte secuencial como la carga del grafo).

**Precálculo importante:** en vez de correr Dijkstra por cada agente, calcular una sola vez Dijkstra multi-fuente desde la zona segura sobre el grafo invertido. Así cada agente consulta su tiempo de viaje en O(1). Comparar con el enfoque ingenuo (Dijkstra por agente) también sirve como experimento.

---

## 5. Requisitos del profesor (checklist)

- [ ] Tema relevante: problema real de Chile (riesgo de tsunami).
- [ ] Aplica técnicas de paralelización vistas en clases.
- [ ] Demo completa en **menos de 5 minutos**.
- [ ] Paralelización ajustada a los núcleos del notebook donde se ejecuta.
- [ ] Comparación **secuencial vs. paralelo** con tiempos, speedup y eficiencia.
- [ ] Código listo para ejecutarse y revisarse en clase.
- [ ] Se puede explicar cada parte del código y justificar decisiones.
- [ ] Resultados visuales claros (mapa y gráficos).

---

## 6. Requisitos técnicos

**Lenguaje:** Python 3.10+ (ajustar a lo visto en clases)

**Librerías:**
```
osmnx
networkx
numpy
pandas
matplotlib
numba          # opcional
folium         # opcional, mapas interactivos
tqdm           # barra de progreso
```

**Hardware:** notebook con 4–8 núcleos. El número de procesos se detecta con `os.cpu_count()` y no se excede.

**Ejecución offline:** guardar el grafo y las elevaciones en disco (`.graphml` / `.npy`) para que la demo funcione sin internet.

---

## 7. Estructura sugerida del repositorio

```
tsunami-evacuacion/
├── CLAUDE.md
├── README.md
├── requirements.txt
├── data/
│   ├── iquique.graphml        # grafo precalculado
│   └── elevaciones.npy
├── src/
│   ├── grafo.py               # descarga/carga del grafo y elevaciones
│   ├── agentes.py             # generación de agentes
│   ├── simulacion.py          # lógica de un escenario (secuencial)
│   ├── paralelo.py            # versiones paralelas (Pool, chunks, reducción)
│   ├── benchmark.py           # mide tiempos con 1, 2, 4, 8 procesos
│   └── visualizacion.py       # mapa de calor, animación, gráficos
├── main.py                    # demo de < 5 minutos
└── notebooks/
    └── demo.ipynb
```

---

## 8. Métricas y benchmark

Tabla a completar en la presentación (mismo problema, distinto número de procesos):

| Procesos | Tiempo (s) | Speedup S = T₁/Tₚ | Eficiencia E = S/p |
|---|---|---|---|
| 1 (secuencial) | | 1,00 | 1,00 |
| 2 | | | |
| 4 | | | |
| 8 | | | |

Gráficos recomendados:
1. Speedup real vs. speedup ideal.
2. Eficiencia según número de procesos.
3. Tiempo según cantidad de agentes (escalabilidad del problema).

**Resultados del modelo:**
- Mapa de calor: probabilidad de no alcanzar zona segura por sector.
- Histograma de tiempos de evacuación.
- Animación corta de la evacuación en un escenario.

---

## 9. Plan de trabajo

| Etapa | Contenido |
|---|---|
| 1 | Obtener grafo y elevaciones, definir zona segura, guardar en disco |
| 2 | Generar agentes y simular un escenario en secuencial |
| 3 | Validar resultados (¿tiene sentido el mapa?) |
| 4 | Paralelizar escenarios con `multiprocessing` |
| 5 | Paralelizar agentes por chunks + reducción |
| 6 | Benchmark con 1, 2, 4, 8 procesos y gráficos |
| 7 | Visualización y animación |
| 8 | Ensayo de la demo en < 5 minutos y preparación de preguntas |

**Extensiones si sobra tiempo:** congestión de calles, modelo con memoria compartida, versión con `numba`, comparar dos ciudades, probar rutas alternativas con calles bloqueadas.

---

## 10. Guion de la presentación (5 minutos)

1. **Problema (30 s):** riesgo de tsunami en Chile y por qué importa el tiempo de evacuación.
2. **Modelo (45 s):** grafo, agentes, zona segura, Monte Carlo.
3. **Paralelización (60 s):** qué se paraleliza, por qué, y cómo.
4. **Demo en vivo (90 s):** ejecución secuencial vs. paralela con tiempos.
5. **Resultados (60 s):** speedup, eficiencia y mapa de calor.
6. **Conclusiones (15 s):** hallazgos y limitaciones.

---

## 11. Posibles preguntas del profesor

- ¿Por qué usaron procesos y no hilos? (GIL de Python, trabajo limitado por CPU)
- ¿Qué parte del programa sigue siendo secuencial y cómo afecta el speedup? (Amdahl)
- ¿Cómo evitaron condiciones de carrera o copias innecesarias de datos?
- ¿Cómo repartieron el trabajo y cómo balancearon la carga?
- ¿Qué pasa si aumentan agentes o escenarios? ¿Escala bien?
- ¿Cómo validaron que el resultado paralelo es igual (o estadísticamente equivalente) al secuencial? (usar semillas aleatorias por escenario)
- ¿Cómo cambiaría la solución en un cluster con MPI?

---

## 12. Notas de implementación importantes

- **Reproducibilidad:** usar una semilla distinta y fija por escenario (`np.random.SeedSequence.spawn`) para que secuencial y paralelo den los mismos resultados.
- **Cuidado con la comparación justa:** mismo número de agentes y escenarios en todas las ejecuciones.
- **Overhead:** si el trabajo por tarea es muy chico, la paralelización no ayudará; ajustar el tamaño de chunk.
- **Windows/macOS:** proteger el código principal con `if __name__ == "__main__":` al usar `multiprocessing`.
- **Tiempo de la demo:** dimensionar el problema (agentes y escenarios) para que la versión secuencial tarde algunos segundos o pocos minutos, y la paralela se note claramente más rápida.
- **Aviso en la presentación:** es un modelo simplificado con fines educativos, no una herramienta oficial de planificación (los planes reales los realizan SHOA y ONEMI/SENAPRED).
