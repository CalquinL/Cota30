# Guion de apoyo — "Minuto Cero" (menos de 5 minutos)

Guion específico para presentar **`modelo.html`** ("Minuto Cero":
[cota30.vercel.app/modelo.html](https://cota30.vercel.app/modelo.html)) de principio a
fin, sección por sección. Útil cuando la exposición se enfoca solo en problema +
modelo + paralelización (sin correr la demo en vivo ni mostrar el benchmark de
Cota 30) — por ejemplo, una charla corta, un avance de proyecto, o la primera
mitad de una presentación más larga.

Para el guion completo de 5 minutos con demo en vivo y resultados, ver
`docs/guion_presentacion.md`. Todo el motor de simulación está en Java
(`java/src/tsunami/`); Python solo queda para `tools/exportar_csv.py`, que
convierte el grafo ya descargado a un formato simple que Java lee sin
dependencias.

---

## Antes de empezar

- Tener `modelo.html` abierto y arriba de todo (sección `#top`).
- Decidir si vas a hacer *scroll* manual o usar el menú superior (Problema /
  Modelo / Algoritmo / Paralelización) para saltar entre secciones — el menú
  es más seguro si se te acaba el tiempo en alguna parte.
- Este guion asume que **no** vas a mostrar Cota 30 en esta charla; si sí vas
  a mostrarlo después, usa el cierre alternativo de la sección final.

---

## (0:00–0:20) Portada — por qué "Minuto Cero"

Mostrar la sección inicial (`#top`).

> "Esto se llama Minuto Cero porque es el instante exacto en que el suelo deja
> de temblar y empieza a correr el reloj. El sismo dura un minuto. La
> evacuación que vamos a simular dura veinte."

## (0:20–1:10) El problema

Scroll a `#problema`. Señalar el dato del terremoto de 2014 y después el
diagrama de la línea de tiempo.

> "Chile está sobre el límite de subducción entre las placas de Nazca y
> Sudamericana. El 1 de abril de 2014 un terremoto de magnitud 8.2 frente a
> Iquique obligó a evacuar la ciudad en minutos — ese episodio real es
> literalmente el escenario que simulamos.
>
> Iquique es un caso exigente a propósito: es una franja de ciudad angosta
> pegada al mar, con un cerro empinado a pocas cuadras. La zona segura está
> cerca, pero el tiempo también es corto."

Señalar el diagrama de la carrera (Agente A vs. Agente B):

> "Cada agente de la simulación corre literalmente esta carrera: tiempo de
> reacción más tiempo de caminata, contra el minuto 20. El Agente A reacciona
> rápido y llega a los 12 minutos. El Agente B reacciona tarde, y a los 20
> minutos todavía está en la calle cuando llega la ola. Misma regla para los
> dos — la diferencia es la suerte de dónde y cuándo les tocó."

## (1:10–2:10) El modelo

Scroll a `#modelo`. Señalar primero el diagrama de pipeline (OSM → red
peatonal → elevación → zona segura).

> "Nada de esto es inventado. Descargamos el grafo peatonal real de Iquique
> desde OpenStreetMap — 1766 nodos, 4694 aristas — y la elevación real de
> cada nodo desde una API pública. Definimos zona segura como todo nodo sobre
> cota 30 metros: en nuestros datos, 1086 de esos 1766 nodos."

Señalar la ficha de agente:

> "Sobre ese grafo caminan los agentes. Cada uno tiene un nodo de origen bajo
> cota 30, una velocidad de caminata — más lenta si tiene movilidad reducida
> —, un tiempo de reacción antes de empezar a moverse, y como destino el nodo
> seguro más cercano."

Señalar los cuatro "knobs" de Monte Carlo:

> "Y esto no se corre una sola vez: se corren cientos de escenarios, cada uno
> sorteando su propia reacción promedio, su porcentaje de movilidad reducida,
> sus calles bloqueadas por el sismo, y si es de día o de noche."

## (2:10–3:30) El algoritmo que importa más que los núcleos

Scroll a `#algoritmo`. Esta es la sección central — tomarse el tiempo acá.
Señalar primero el panel izquierdo del diagrama (ingenuo), después el derecho
(optimizado).

> "Antes de hablar de paralelizar nada, hay una decisión que importa mucho
> más: cómo calculamos la distancia de cada agente a la zona segura.
>
> El enfoque ingenuo —a la izquierda— hace un Dijkstra por cada agente: cada
> uno busca su propio camino hacia la zona segura, de forma independiente.
> Con N agentes, son N búsquedas completas sobre el grafo.
>
> El enfoque optimizado —a la derecha— agrega un nodo virtual conectado con
> costo cero a *todos* los nodos seguros, y corre un único Dijkstra hacia
> afuera desde ese nodo. Una sola búsqueda calcula, de una vez, la distancia
> de todos los agentes."

Señalar el recuadro naranja con los números (0.46 s → 0.002 s):

> "La diferencia no se mide en núcleos, se mide en órdenes de magnitud: con
> 5000 agentes, el enfoque ingenuo tarda 0.46 segundos. El optimizado, 0.002
> segundos — unas 250 veces más rápido, y la brecha sigue creciendo cuantos
> más agentes agreguemos, porque el ingenuo escala linealmente con la
> cantidad de agentes y el optimizado no escala en absoluto. Ninguna cantidad
> de procesos iba a cerrar esa brecha. Por eso el algoritmo se decide antes
> de pensar en paralelizar."

## (3:30–4:40) Paralelización

Scroll a `#paralelizacion`. Señalar primero por qué procesos y no hilos,
después el diagrama de arquitectura.

> "Con el algoritmo resuelto, lo que queda sí es terreno fértil para
> paralelizar: los escenarios Monte Carlo son completamente independientes
> entre sí. Usamos procesos —JVMs separadas, no hilos—. Java no tiene GIL,
> así que esto no es una necesidad del lenguaje: es una decisión a propósito,
> para demostrar paralelismo real de sistema operativo y acercarnos al
> componente *distribuida* del curso."

Señalar el diagrama (coordinador → workers → reduce), siguiendo las flechas:

> "Un proceso coordinador lanza varias JVMs worker y les reparte las semillas
> de los escenarios por sockets TCP. Cada worker carga el grafo una sola vez,
> al arrancar — no en cada tarea —, y adjunta el arreglo de elevaciones desde
> un archivo mapeado en memoria en vez de recibir una copia: memoria
> compartida real entre procesos del sistema operativo. Cada worker devuelve
> un resultado parcial por el mismo socket, y el coordinador los combina al
> final: eso es la reducción."

Señalar brevemente la lista de niveles si queda tiempo, o nombrarlos de
corrido:

> "En resumen: tareas independientes repartidas entre procesos, comunicación
> por sockets, reducción de resultados parciales, y memoria compartida real
> —vía archivo mapeado— para no copiar el arreglo de elevaciones en cada
> proceso."

## (4:40–5:00) Cierre

**Si esta es toda la charla:**

> "Este modelo y esta arquitectura son la base para medir lo que de verdad
> importa: cuánto se gana en tiempo real al paralelizar, y si el resultado
> sigue siendo el mismo. Esos números — speedup, eficiencia, mapa de riesgo —
> están en el panel de resultados, Cota 30."

**Si vas a seguir con la demo y Cota 30 a continuación:**

> "Con esto como base, veamos ahora los números reales: cuánto se gana
> paralelizando, y si el resultado cambia o no."

(Pasar a `docs/guion_presentacion.md`, minuto 2:15 en adelante — demo en vivo
y resultados.)

---

## Preguntas que pueden surgir en esta mitad de la charla

Mismas respuestas detalladas que `docs/guion_presentacion.md` sección 2;
las más probables de que surjan acá, por tema:

- **"¿Por qué asumen 20 minutos de arribo del tsunami?"** — Es un parámetro
  configurable (`tiempo_tsunami_min`), no un dato medido; 20 minutos es un
  orden de magnitud razonable para un tsunami de campo cercano en la costa
  chilena, usado como valor por defecto para la demo.
- **"¿De dónde sale la ponderación de orígenes hacia el centro de día?"** —
  Es una aproximación (mezcla gaussiana centrada en el centro cívico): no se
  usaron datos reales de densidad poblacional por manzana, y se explicita
  como limitación del modelo.
- **"¿Por qué procesos y no hilos?"** / **"¿Cómo evitan condiciones de
  carrera?"** / **"¿Cómo repartieron la carga?"** — ver las respuestas
  completas en `docs/guion_presentacion.md`.
