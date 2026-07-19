# RouteMAs — Electric Truck Logistics Optimizer

A self-contained Java simulation that plans and optimizes delivery routes for a fleet of **electric trucks** on a linear road model. It accounts for battery capacity, energy consumption, cargo weight, per-segment traffic, and on-route charging stations, then searches for the fleet configuration that minimizes a weighted mix of energy, time, and carbon.

An accompanying `index.html` visualizes the linear route map in the browser.

## What it models

- **Fleet (garage):** truck types with battery capacity, consumption (kWh/km), and max load.
- **Orders:** deliveries with distance (km), weight, and a traffic factor per segment.
- **Stations:** on-route charging points with position and charge speed.
- **Realistic route simulation:** symmetric outbound/return traffic, segment-by-segment energy and time, and predictive charging (charges only enough to cover future needs plus a 10% safety margin).
- **Optimization:** evaluates every viable fleet subset (power set) with a couple of order orderings and picks the lowest weighted score:

  ```
  score = 0.4·energy + 0.4·(time·100) + 0.2·carbon
  ```

- **Reporting:** detailed per-truck breakdown plus a comparison against a naive traffic-free model, including carbon efficiency metrics (KVE).

## Requirements

- JDK 11 or newer (uses only the standard library — no external dependencies).

## Build & run

```bash
javac RealisticLogisticsSystem.java
java RealisticLogisticsSystem
```

The `main` method contains a sample scenario (3 truck types, 4 orders, 3 stations). Edit the `garage`, `orders`, and `stations` lists in `main` to model your own case.

## Route map visualization

Open `index.html` directly in a browser to see the linear route/traffic map.

## Output

The program prints, in Turkish:

- the optimal fleet and its assignments,
- total energy / time / charge time / carbon,
- a per-truck segment and charging log,
- a comparison table (realistic vs. traffic-free model) with difference analysis.

## Project structure

```
RouteMAs/
├── RealisticLogisticsSystem.java   # simulation + optimizer + reporting
└── index.html                      # linear route map visualization
```
