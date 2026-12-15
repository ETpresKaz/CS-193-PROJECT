# Orbital Simulator equations

Last updated 2026-12-10.

## Overview

Every equation the simulator uses, with the Java class that implements it. All quantities are SI: meters, seconds, kilograms, m/s, m/s².

The world is a flat 2D plane with x to the right and y up. The camera flips y when drawing to screen pixels. Earth starts at the origin.

| Symbol | Meaning | Units |
| --- | --- | --- |
| G | Gravitational constant, 6.67430 × 10⁻¹¹ | m³/(kg·s²) |
| M, m | Mass of a central body, mass of an orbiting body | kg |
| μ | Gravitational parameter of a central body, μ = G·M | m³/s² |
| **r**, r | Position relative to the central body, and its length | m |
| **v**, v | Velocity relative to the central body, and its length | m/s |
| a | Semi-major axis of an orbit | m |
| e | Eccentricity of an orbit | none |
| Δv | Change in speed from a burn | m/s |
| dt | Physics time step | s |

Bold letters are 2D vectors (Vector2D.java). In this 2D world the cross product r × v is a single number: rₓvᵧ − rᵧvₓ.

## Gravity and N-body

Each body is pulled by every other body, and the pulls add up. This is Newton's law of gravitation written as an acceleration (Gravity.calculateAcceleration):

```math
\mathbf{a}_{\text{target}} = \frac{G\,M_{\text{source}}}{|\mathbf{d}|^{3}}\,\mathbf{d}, \qquad \mathbf{d} = \mathbf{r}_{\text{source}} - \mathbf{r}_{\text{target}}
```

Dividing by |d|³ instead of |d|² is what turns d into a unit direction. The total on one body sums over every other body (Gravity.totalAcceleration):

```math
\mathbf{a}_i = \sum_{j \neq i} \frac{G\,M_j}{|\mathbf{r}_j - \mathbf{r}_i|^{3}}\,(\mathbf{r}_j - \mathbf{r}_i)
```

By Newton's third law the force on i from j is equal and opposite to the force on j from i, so the system's total momentum stays constant. The tests check this.

The ship's 1,000 kg pulls on Earth at about 10⁻²¹ m/s². It is included so that every body truly affects every other.

## Integration and time warp

The simulator moves every body forward with velocity Verlet (Integrator.stepAll). It keeps orbits stable over thousands of laps, where simple Euler steps would slowly spiral outward.

```math
\mathbf{r}_{n+1} = \mathbf{r}_n + \mathbf{v}_n\,dt + \tfrac{1}{2}\,\mathbf{a}_n\,dt^{2}
```

```math
\mathbf{v}_{n+1} = \mathbf{v}_n + \tfrac{1}{2}\,(\mathbf{a}_n + \mathbf{a}_{n+1})\,dt
```

The order matters when there are several bodies:

1. Compute the acceleration aₙ of every body.
2. Move every body to rₙ₊₁.
3. Compute every aₙ₊₁ from the new positions.
4. Update every velocity with the average acceleration.

Finishing one body before starting the next would make the forces lopsided and break momentum conservation. Engine thrust is added to the ship's acceleration in steps 1 and 3.

The time step depends on the time warp (TimeWarp.timeStepFor):

```math
dt = 0.1\,\text{s} \times \max\!\left(1,\ \frac{\text{warp}}{4096}\right)
```

Up to 4,096× the step is 0.1 s. Above that it grows with the warp, reaching 1.6 s at 65,536×, so the number of physics steps per real second stays at about 41,000.

## Starting conditions

Each scenario starts the ship on a circular orbit (Scenarios.java). A circular orbit at radius r needs this sideways speed:

```math
v_{\text{circ}} = \sqrt{\frac{\mu}{r}}
```

The Moon orbits Earth while Earth pulls back on it, so its relative speed uses the combined mass:

```math
v_{\text{Moon, rel}} = \sqrt{\frac{G\,(M_{\text{Earth}} + M_{\text{Moon}})}{r_{\text{Moon}}}} \approx 1{,}024.5\ \text{m/s}
```

If only the Moon moved at the start, the whole system would carry momentum and drift off screen. Every velocity therefore has the center-of-mass velocity subtracted:

```math
\mathbf{v}_{\text{cm}} = \frac{\sum_i m_i\,\mathbf{v}_i}{\sum_i m_i}, \qquad \mathbf{v}_i \leftarrow \mathbf{v}_i - \mathbf{v}_{\text{cm}}
```

Total momentum then starts at zero, and the barycenter stays fixed. Earth ends up moving at about 12.4 m/s, wobbling around that shared center once a month.

## Sphere of influence and reference body

The ship is said to orbit the Moon when it is within about 66,000 km of it, and Earth otherwise. That boundary is the Laplace sphere of influence (Simulation.sphereOfInfluenceRadius):

```math
r_{\text{SOI}} = a\left(\frac{m}{M}\right)^{2/5}
```

Here a is the moon's distance from its primary, m is the moon's mass and M is the primary's mass. For the Moon: 384,400 km × (0.0123)^0.4 ≈ 66,000 km.

The reference body is the smallest sphere of influence containing the ship, falling back to Earth. Each step, the simulator uses it for:

- burn directions: prograde is along **v**<sub>ship</sub> − **v**<sub>body</sub>, and radial is along **r**<sub>ship</sub> − **r**<sub>body</sub>
- the HUD's altitude, speed, apoapsis and periapsis
- the ship's trail, which is stored relative to the reference body and restarts when it changes

The ship crashes when its distance to any body's center is at most that body's radius.

## Orbital elements

The shape of the ship's orbit comes from its position and velocity relative to the reference body (OrbitalElements.of). This treats the reference body as the only source of gravity.

Specific orbital energy, which is negative for a closed orbit:

```math
\varepsilon = \frac{v^{2}}{2} - \frac{\mu}{r}
```

Semi-major axis, half the orbit's longest width:

```math
a = -\frac{\mu}{2\varepsilon}
```

Eccentricity vector, which points toward periapsis. Its length e is 0 for a circle, between 0 and 1 for an ellipse, and above 1 for an escape:

```math
\mathbf{e} = \frac{\left(v^{2} - \frac{\mu}{r}\right)\mathbf{r} - (\mathbf{r}\cdot\mathbf{v})\,\mathbf{v}}{\mu}
```

Specific angular momentum, a single number in 2D:

```math
h = \mathbf{r} \times \mathbf{v}
```

Closest and farthest distances from the body's center. Subtract the body's radius to get the altitudes shown in the HUD:

```math
r_{p} = \frac{h^{2}}{\mu\,(1+e)}, \qquad r_{a} = \frac{h^{2}}{\mu\,(1-e)}
```

The periapsis formula holds for every orbit shape. The apoapsis formula applies only when e < 1; otherwise apoapsis is infinite.

Period, the time for one full orbit:

```math
T = 2\pi\sqrt{\frac{a^{3}}{\mu}}
```

Vis-viva, the speed at any point on an orbit, used by the Hohmann planner:

```math
v = \sqrt{\mu\left(\frac{2}{r} - \frac{1}{a}\right)}
```

## Hohmann transfer

A Hohmann transfer is the cheapest two-burn move between two circular orbits around the same body (HohmannTransfer.java). Burn 1 stretches the orbit so it touches the target radius. Burn 2, half an orbit later, rounds it off.

The transfer orbit spans the start radius r₁ and the target radius r₂:

```math
a_{t} = \frac{r_{1} + r_{2}}{2}
```

Burn 1 at r₁ and burn 2 at r₂, each using vis-viva for the speed on the transfer orbit:

```math
\Delta v_{1} = \sqrt{\mu\left(\frac{2}{r_{1}} - \frac{1}{a_{t}}\right)} - \sqrt{\frac{\mu}{r_{1}}}
```

```math
\Delta v_{2} = \sqrt{\frac{\mu}{r_{2}}} - \sqrt{\mu\left(\frac{2}{r_{2}} - \frac{1}{a_{t}}\right)}
```

The time between the two burns is half the transfer orbit's period:

```math
t_{\text{transfer}} = \pi\sqrt{\frac{a_{t}^{3}}{\mu}}
```

Both Δv values are signed: positive means a prograde burn, negative means retrograde. A transfer down to a lower orbit gives two negative burns. The total cost is |Δv₁| + |Δv₂|.

The planner in the HUD measures burn 1 against the ship's actual speed rather than the circular speed, so a slightly non-circular orbit still gets a usable number:

```math
\Delta v_{1} = \sqrt{\mu\left(\frac{2}{r_{1}} - \frac{1}{a_{t}}\right)} - v_{\text{now}}
```

This is exact only when the ship is moving sideways to the body: on a circular orbit, or at periapsis or apoapsis.

## Moon targeting

A trip to the Moon is a Hohmann transfer from low Earth orbit, timed so the Moon is at the far end when the ship gets there (LunarTransfer.java). It uses patched conics: only Earth's gravity on the way out, then only the Moon's once the ship arrives. All angles are measured in the ship's direction of travel, so clockwise orbits work too.

Angular rate of a body around Earth, from its position and velocity relative to Earth:

```math
\omega = \frac{\mathbf{r} \times \mathbf{v}}{r^{2}}
```

The Moon moves ahead by ω<sub>Moon</sub> × t<sub>transfer</sub> during the coast, and the ship travels 180°. So at burn 1 the Moon must lead the ship by:

```math
\theta_{\text{needed}} = \pi - \omega_{\text{Moon}}\, t_{\text{transfer}} \approx 115.6^{\circ}
```

The current lead is the signed angle from the ship to the Moon, wrapped to 0–360°. The ship laps the Moon, so the lead shrinks at the closing rate, and windows repeat every synodic period:

```math
t_{\text{window}} = \frac{\theta_{\text{now}} - \theta_{\text{needed}}}{\omega_{\text{ship}} - \omega_{\text{Moon}}}, \qquad T_{\text{synodic}} = \frac{2\pi}{\omega_{\text{ship}} - \omega_{\text{Moon}}}
```

The ship arrives at apoapsis moving slower than the Moon in the same direction. Its speed relative to the Moon, v∞, comes from vis-viva at the transfer's apoapsis:

```math
v_{\infty} = \left|\, v_{\text{Moon}} - \sqrt{\mu_{\text{Earth}}\left(\frac{2}{r_{a}} - \frac{1}{a_{t}}\right)} \,\right|
```

Aiming at the Moon's center would hit it, because the Moon's gravity bends the path inward. To pass at periapsis radius r<sub>p</sub> instead, the apoapsis is aimed a distance b inside the Moon's orbit, on the Earth side:

```math
b = r_{p}\sqrt{1 + \frac{2\,\mu_{\text{Moon}}}{r_{p}\,v_{\infty}^{2}}}, \qquad r_{a} = r_{\text{Moon}} - b
```

v∞ depends on r<sub>a</sub> and b depends on v∞, so the planner repeats the pair of calculations three times until they settle. Passing on the Earth side gives a counterclockwise lunar orbit, the same direction as the Moon's orbit around Earth.

The capture burn at closest approach slows the ship from its flyby speed to circular speed around the Moon:

```math
\Delta v_{\text{capture}} = \sqrt{v_{\infty}^{2} + \frac{2\,\mu_{\text{Moon}}}{r_{p}}} - \sqrt{\frac{\mu_{\text{Moon}}}{r_{p}}}
```

The first term is the flyby speed at periapsis. It is energy conservation: v∞²/2 = v<sub>p</sub>²/2 − μ/r<sub>p</sub>. The burn is retrograde.

## Finite burns, delta-v tracking and the predicted path

The engine gives a constant 10 m/s², so a burn takes time instead of happening instantly (Spacecraft.java):

```math
t_{\text{burn}} = \frac{|\Delta v|}{10\ \text{m/s}^{2}}
```

The 3,082 m/s Moon departure takes about 308 s, roughly 20° of a low Earth orbit. The burn is centered on the window, so the planner says to start half a burn early:

```math
t_{\text{start}} = t_{\text{window}} - \tfrac{1}{2}\,t_{\text{burn}}
```

Each physics step adds the engine's work to two counters: one for the current burn and one for the whole flight. The burn counter restarts when a different burn mode begins:

```math
\Delta v_{\text{used}} \mathrel{+}= |\mathbf{a}_{\text{thrust}}|\, dt
```

A long burn is a little less efficient than an instant one, because much of it happens away from the ideal point. Burning for exactly the planned 3,082 m/s raised apoapsis to only 350,000 km instead of 379,000 km, and missed the Moon by 30,500 km. Burning until the apoapsis reaches the target used 3,091 m/s and passed 10 km above the Moon. The planner therefore says when to cut the engine by apoapsis, not by delta-v.

The predicted path copies every body and runs them forward with the engine off and full N-body gravity (TrajectoryPredictor.java). Its step size shrinks near bodies and grows in empty space:

```math
dt = \operatorname{clamp}\!\left(0.002 \cdot \min_{i}\frac{|\mathbf{r}_{\text{ship}} - \mathbf{r}_i|}{|\mathbf{v}_{\text{ship}} - \mathbf{v}_i|},\ 1\ \text{s},\ 120\ \text{s}\right)
```

It runs for 1.05 orbital periods (at most 30 days), or 10 days on an escape path, and refreshes 10 times a second. Each run takes about 10 ms. For the Moon transfer it predicted a 580 km closest approach where the real flight reached 572 km. It also reports the closest approach to each body and warns of any predicted impact.

## Autopilot

The autopilot flies Earth to Moon (key 8) or Moon to Earth (key 9) with the same engine as the player (Autopilot.java). In testing, both trips ended in round orbits: 94 × 103 km around the Moon, and 339 × 424 km around Earth.

**Exact burns.** On the last physics step of a burn, the engine throttles down so the burn ends on the planned delta-v instead of overshooting by up to a full step:

```math
\text{throttle} = \min\!\left(1,\ \frac{\Delta v_{\text{remaining}}}{10\ \text{m/s}^{2} \cdot dt}\right)
```

**Leaving the Moon.** The ship must leave the Moon heading backwards along the Moon's path. That leaves it slower than the Moon in Earth's frame, at the high point of a transfer orbit down to 400 km. The escape speed and the hyperbola's shape are:

```math
v_{\infty} = v_{\text{Moon}} - \sqrt{\mu_{\text{Earth}}\left(\frac{2}{r_{\text{Moon}}} - \frac{1}{a_{t}}\right)}, \qquad e = 1 + \frac{r\,v_{\infty}^{2}}{\mu_{\text{Moon}}}
```

On a hyperbola the outgoing direction lies ν∞ past periapsis, so the burn happens ν∞ before the backwards direction, centered on that point:

```math
\nu_{\infty} = \arccos\!\left(-\frac{1}{e}\right), \qquad \Delta v_{\text{escape}} = \sqrt{v_{\infty}^{2} + \frac{2\,\mu_{\text{Moon}}}{r}} - v_{\text{now}}
```

**Time to periapsis.** Capture burns are centered on closest approach, so the autopilot needs to know how long until it arrives. It solves Kepler's equation from the current orbit (OrbitalElements.getTimeToPeriapsis):

```math
\text{ellipse: } \cos E = \frac{1 - r/a}{e},\quad M = E - e\sin E,\quad t = \frac{M}{\sqrt{\mu/a^{3}}}
```

```math
\text{hyperbola: } \cosh F = \frac{1 - r/a}{e},\quad M = e\sinh F - F,\quad t = \frac{M}{\sqrt{\mu/(-a)^{3}}}
```

**Course corrections.** Twice during the coast, the autopilot searches for a small prograde or retrograde burn that makes the predicted closest approach land on the target. It runs the trajectory predictor with different trial burns and uses this error:

```math
f(\Delta v) = s(\Delta v)\, d_{\min}(\Delta v) - s_{\text{target}}\, r_{\text{target}}
```

Here d<sub>min</sub> is the predicted closest distance to the body's center and s = ±1 is the direction the ship swings around it. The sign keeps f smooth as the aim moves across the body. The search widens until f changes sign, then halves the range until the miss is under 5 km. Corrections in testing were 0.17 m/s outbound and 68.75 m/s on the way home.

**Capture.** The capture burn starts half a burn before periapsis. It stops when the orbit is bound and its eccentricity stops falling, which is as round as that burn can make it.

**Time warp.** Each part of the trip has a share of real time (waiting 7 s, departure 4 s, coasting 33 s, capture 4 s). The warp is set so the remaining simulated time fits the remaining share:

```math
\text{warp} = \operatorname{clamp}\!\left(\frac{t_{\text{sim, remaining}}}{\max(0.5\ \text{s},\ t_{\text{real, left}})},\ 1,\ 65536\right)
```

In a 60 frames-per-second replay of the app's loop, each trip took about 60 real seconds.

## Reference values

The constants in Constants.java and Spacecraft.java, and the results they produce. The worked results are checked by the unit tests or were measured in the simulator.

| Quantity | Value | Where it comes from |
| --- | --- | --- |
| Gravitational constant G | 6.67430 × 10⁻¹¹ m³/(kg·s²) | Constants.java |
| Earth mass | 5.9722 × 10²⁴ kg | Constants.java |
| Earth radius | 6,371 km | Constants.java |
| Moon mass | 7.342 × 10²² kg | Constants.java |
| Moon radius | 1,737.4 km | Constants.java |
| Earth–Moon distance | 384,400 km | Constants.java |
| Engine thrust | 10 m/s² | Spacecraft.java |
| Circular speed at 400 km | 7,672.6 m/s | v = √(μ/r) |
| Period at 400 km | 92.4 min | T = 2π√(a³/μ) |
| Escape speed at 400 km | 10,850.7 m/s | v = √(2μ/r) |
| Moon's speed relative to Earth | 1,024.5 m/s | Starting conditions |
| Moon's orbital period | 27.28 days | T = 2π√(a³/G(M+m)) |
| Earth's wobble speed | 12.4 m/s | Zero-momentum frame |
| Moon's sphere of influence | 66,169 km | Laplace formula |
| 400 km → geostationary, burn 1 | 2,399.4 m/s | Hohmann transfer |
| 400 km → geostationary, burn 2 | 1,457.2 m/s | Hohmann transfer |
| 400 km → geostationary, total and time | 3,856.6 m/s in 5.29 h | Hohmann transfer |
| Moon transfer, burn 1 | 3,082.5 m/s, about 308 s | Moon targeting |
| Moon transfer, coast time | 4.88 days | Moon targeting |
| Moon lead angle needed at burn 1 | 115.6° | Moon targeting |
| Arrival speed relative to the Moon (v∞) | 832 m/s | Moon targeting |
| Aim offset inside the Moon's orbit | 5,419 km | Moon targeting |
| Capture burn into a 100 km lunar orbit | 822 m/s retrograde | Moon targeting |
| Instant burn 1, measured closest approach | 572 km | Simulator, LunarTransferTest |
| 308 s burn to target apoapsis, measured closest approach | 10 km (predictor said 17 km) | Simulator, LunarTransferTest |
| Autopilot to the Moon | 94 × 103 km lunar orbit, 3,904 m/s | Simulator, AutopilotTest |
| Autopilot back to Earth | 339 × 424 km Earth orbit | Simulator, AutopilotTest |
