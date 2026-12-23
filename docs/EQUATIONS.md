# Orbital Simulator equations

Last updated 2026-12-15.

## Overview

Every equation the simulator uses, with the Java class that implements it. All quantities are SI: meters, seconds, kilograms, m/s, m/s².

The world is 3D, in the J2000 ecliptic frame: the xy plane is the plane of Earth's orbit, x points to the March equinox and z to ecliptic north. The view looks down from +z, with x to the right and y up; the camera flips y when drawing to screen pixels. The solar system's barycenter is at the origin.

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

Bold letters are 3D vectors (Vector3D.java). Everything works in 3D. The trip planners measure angles in the plane they matter in, as turns round that plane's normal **n**: the ship's own orbit for a launch window to a moon or an escape, and the departure body's orbit for a window between planets. A target tilted out of that plane is measured where it sits when laid flat onto it, and the course corrections take out the tilt.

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

Ships are pulled by every planet and moon but don't pull back. A 1,000 kg ship pulls on Earth at about 10⁻²¹ m/s², which is below what a double can even register next to the Sun's 0.006 m/s² pull on Earth, so leaving it out changes no number in the simulation. It is also what lets each ship take its own shorter steps (next section).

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

Finishing one body before starting the next would make the forces lopsided and break momentum conservation.

**Ships take their own steps** (Integrator.stepSystem). The planets and moons take one step together as above. Then each ship is moved through that step in as many shorter Verlet steps as its orbit needs, no longer than 1% of the time scale of its closest encounter:

```math
h = 0.01 \times \min_i \left( \sqrt{\frac{d_i^3}{G M_i}},\ \frac{d_i}{|\mathbf{v} - \mathbf{v}_i|} \right)
```

That is about 9 s in low Earth orbit (600 steps an orbit), and days out between the planets, where the ship just takes the planets' step. Partway through the step, each body's position comes from cubic Hermite interpolation between its positions **r₀**, **r₁** and velocities **v₀**, **v₁** at the two ends (s = t/dt):

```math
\mathbf{r}(s) = (2s^3 - 3s^2 + 1)\,\mathbf{r}_0 + (s^3 - 2s^2 + s)\,dt\,\mathbf{v}_0 + (-2s^3 + 3s^2)\,\mathbf{r}_1 + (s^3 - s^2)\,dt\,\mathbf{v}_1
```

A ship that ends a short step inside a body has crashed there, even in the middle of a long step. Engine thrust is held for the whole step and added to the ship's acceleration.

The time step depends on the time warp (TimeWarp.timeStepFor):

```math
dt = \min\!\left(300\,\text{s},\ 0.1\,\text{s} \times \max\!\left(1,\ \frac{\text{warp}}{4096}\right)\right)
```

Up to 4,096× the step is 0.1 s. Above that it grows with the warp, so the number of physics steps per real second stays at about 41,000. It stops growing at 300 s, which still gives Phobos, the fastest moon, 90 steps an orbit. From there up to the top warp of 33,554,432× (a year in about a second) the step count rises to about 110,000 a second, roughly 0.4 s of computing per real second.

## Starting conditions

The world, meaning the Sun, the 8 planets and 11 moons, comes from `src/main/resources/solar_system.json` (World.java). Every scenario loads the same world and only adds ships, each on a circular orbit (Scenarios.java). A circular orbit at radius r needs this sideways speed:

```math
v_{\text{circ}} = \sqrt{\frac{\mu}{r}}
```

### The data

Each body has a mass, a mean radius and a color. Every body except the Sun names its parent and its orbit around that parent: semi-major axis a, eccentricity e, inclination i, longitude of the ascending node Ω, longitude of periapsis ϖ and mean longitude L at the epoch J2000.0 (2000-01-01 12:00 TT).

- Masses are GM / G, using JPL's measured GM values. GM is known far more precisely than G or the mass alone.
- Planet orbits are JPL's (Standish) Keplerian elements for the J2000 ecliptic, so each planet starts where it really was on 2000-01-01.
- Moon orbits are JPL mean elements. Earth's Moon also starts at its real J2000 place. The other moons' starting angles only spread them around their planet; the file marks these with `startsAtEpoch: false`.
- Every orbit is tilted by its inclination i about its ascending node Ω, the line where it crosses the ecliptic going north. The Moon is tilted 5.145°. The other moons orbit in their planet's equator, worked out from the planet's IAU north pole: Saturn's moons are tilted 28° like its rings. Triton is tilted 130°, more than 90°, which means it orbits Neptune backwards.

### Orbit to position and velocity

Kepler's equation turns the elements into a position and velocity relative to the parent (World.orbitState), with μ = G(M_parent + m):

```math
M = L - \varpi, \qquad M = E - e \sin E \quad \text{(solved for } E \text{ with Newton's method)}
```

```math
\nu = 2\,\operatorname{atan2}\!\left(\sqrt{1+e}\,\sin\tfrac{E}{2},\ \sqrt{1-e}\,\cos\tfrac{E}{2}\right), \qquad r = a\,(1 - e\cos E)
```

```math
\mathbf{r} = r\,(\cos\nu,\ \sin\nu), \qquad \mathbf{v} = \sqrt{\frac{\mu}{a(1-e^2)}}\,(-\sin\nu,\ e + \cos\nu)
```

These lie in the orbit's own plane with periapsis along x. Three rotations turn them into the ecliptic frame (World.toEcliptic): turn periapsis round from the node by the argument of periapsis ω = ϖ − Ω, tilt the plane up by i about the node line, then swing the node line round to Ω:

```math
\mathbf{r}_{\text{ecliptic}} = R_z(\Omega)\,R_x(i)\,R_z(\omega)\,\mathbf{r}, \qquad \omega = \varpi - \Omega
```

With i = 0 this is a single turn by ϖ in the xy plane. A flat orbit marked `retrograde` is mirrored across the x axis.

Each rotation about an axis **k** (a unit vector) uses Rodrigues' formula (Vector3D.rotateAbout):

```math
\mathbf{v}_{\text{rot}} = \mathbf{v}\cos\theta + (\mathbf{k}\times\mathbf{v})\sin\theta + \mathbf{k}\,(\mathbf{k}\cdot\mathbf{v})(1-\cos\theta)
```

### Barycenters and zero momentum

An orbit describes where a body's whole system is: Earth's elements are for the Earth-Moon barycenter. So each body is pushed back from that point by its moons' weighted offsets:

```math
\mathbf{r}_{\text{body}} = \mathbf{r}_{\text{bary}} - \sum_{c} \frac{m_c}{M_{\text{system}}}\,\mathbf{r}_c, \qquad \text{(same for velocity)}
```

The Sun is placed the same way around the origin. The barycenter of the whole solar system therefore starts at the origin with zero total momentum, and it stays there because momentum is conserved. The Sun ends up wobbling at about 12 m/s, mostly because of Jupiter, and Earth wobbles about 12.4 m/s around the Earth-Moon barycenter.

The tests check the loaded data against known astronomy: Earth starts 0.9833 AU from the Sun (near perihelion in early January), the Moon stays between perigee and apogee, Io goes round Jupiter in 1.769 days, and Earth comes back to its starting point after one sidereal year.

## Body hierarchy

The first celestial body (the Sun) is the top of the hierarchy. Every other body names its parent (the body it orbits), or orbits the first body if it names none. CelestialBody.inCircularOrbit can also place a new body on a circular orbit around its parent in code:

```math
\mathbf{r} = \mathbf{r}_P + d\,\hat{\mathbf{u}}, \qquad \mathbf{v} = \mathbf{v}_P + \sqrt{\frac{G\,(M_P + m)}{d}}\;\hat{\mathbf{u}}_{\perp}
```

A body's sphere of influence below is measured against its own parent, so a moon of another planet works the same way the Moon does. The autopilot flies only between a planet and its moons, never to or from the Sun.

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

Specific angular momentum (OrbitalElements still uses only its z part, as the planners do):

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

## Transfers between planets (and back down from a moon)

The T search plans a transfer from the body B the ship orbits to a body orbiting the same parent P (for example Earth to Mars around the Sun), or down to P itself (for example the Moon back to Earth) (TransferPlanner.java). The transfer is a Hohmann ellipse around P between B's distance r₁ and the target's distance r₂ (or a low orbit around P). Both ends use the vis-viva speed:

```math
a = \frac{r_1 + r_2}{2}, \qquad v_{t}(r) = \sqrt{\mu_P\left(\frac{2}{r} - \frac{1}{a}\right)}, \qquad t = \pi\sqrt{\frac{a^3}{\mu_P}}
```

At each end the ship has a speed left over relative to the body it leaves or reaches (patched conics):

```math
v_{\infty,\text{out}} = |v_t(r_1) - v_B|, \qquad v_{\infty,\text{in}} = |v_{\text{target}} - v_t(r_2)|
```

Leaving a circular orbit of radius r around B, or capturing into one around the target, costs (the burn is cheaper deep in the gravity well, which is the Oberth effect):

```math
\Delta v = \sqrt{v_\infty^2 + \frac{2\mu}{r}} - \sqrt{\frac{\mu}{r}}
```

Arrival ends in a circular orbit 5% of the target's radius up, at least 100 km, but no more than a fifth of the radius for small moons (TransferPlanner.captureAltitude). That is 100 km at the Moon, about 320 km at Earth, about 3,500 km at Jupiter and 50 km at Enceladus. A body can only be orbited if that orbit fits inside three quarters of its sphere of influence. Phobos's gravity only beats Mars's out to 7 km from its center, which is inside Phobos itself, so the autopilot refuses Phobos and Deimos.

### Between planets (or moons of a planet), on their real orbits

Everything below works the same for two moons of one planet, with the planet in place of the Sun. The forecast is then centered on the planet: Jupiter, its four big moons, and the Sun as a single body so the whole system still swings round it. It is sampled a hundred times per orbit of the fastest moon (every 25 minutes for Io) instead of once a day.

Planet orbits are ellipses: Mars is 20% farther from the Sun at its farthest than at its closest. Planning with circles would miss Mars by millions of kilometers, so planet-to-planet plans use the planets' real motion (InterplanetaryTransfer.java).

**The forecast** (Ephemeris.java). The Sun and each planet, merged with its moons into one body at their center of mass, are run forward with N-body gravity and saved once a day. In between, positions and velocities come from the Hermite formula above. Because the forecast must stay accurate for years, it uses Yoshida's 4th-order symplectic integrator: three Verlet-like substeps with weights w₁, w₀, w₁, where w₀ is a step backwards:

```math
w_1 = \frac{1}{2 - 2^{1/3}}, \qquad w_0 = -\frac{2^{1/3}}{2 - 2^{1/3}}
```

The leftover errors cancel to 4th order. After 100 days Mercury is within about 7 km of the full simulation (plain Verlet at the same cost was 570 km off).

**The launch window.** For a departure time t, the ship leaves along the planet's direction of motion: forwards to go out, backwards to go in. Its speed is chosen by bisection so that the far side of the transfer orbit, the aphelion a(1 + e) going out or the perihelion a(1 − e) going in, reaches the target's distance from the Sun when the ship gets there. The orbit comes from the ship's position and velocity around the Sun:

```math
a = -\frac{\mu}{2\left(\frac{v^2}{2} - \frac{\mu}{r}\right)}, \qquad \mathbf{e} = \frac{\left(v^2 - \frac{\mu}{r}\right)\mathbf{r} - (\mathbf{r}\cdot\mathbf{v})\,\mathbf{v}}{\mu}
```

The time to get there comes from Kepler's equation (as in the Autopilot section). The window is the departure time at which the target is exactly at that far point on arrival. The angle between them is followed day by day until it crosses zero, then the crossing is narrowed down by bisection. The plan shows the leftover speeds v∞ at both ends and turns them into burns with the Oberth formula above.

From the J2000 start this gives Earth to Mars in 231 days with Mars 41° ahead (textbook circular orbits: 259 days, 44°), Earth to Venus in 145 days with Venus 53° behind, and Jupiter in 2.8 years, Neptune in 30.4 years. Planets don't depend on ships, so a window is worked out once and kept until it passes. Each takes under 0.1 s.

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

The autopilot (key G) flies the transfer planned with T, using the same engine as the player. It handles altitude changes around the body the ship orbits (AltitudeAutopilot.java), Earth to Moon and Moon back to Earth (MoonAutopilot.java, capturing 5% of Earth's radius up, about 320 km), and one planet to another or one moon to another (SiblingAutopilot.java). What they share, the burns, the capture and the time warp, is in Autopilot.java, and the course correction search is in CourseCorrection.java.

**Searching in the background.** A course correction search predicts dozens of paths, which can take a good part of a second. The search works on a copy of the simulation (Simulation.snapshot), so the app runs it on a background thread. Simulation time holds still until it finishes, so the burn starts at exactly the moment the search was done for, and a trip comes out the same to the last digit as with the search run straight away. Meanwhile the window keeps drawing and taking keys, instead of freezing.

For an altitude change it burns prograde (climbing) or retrograde (dropping) until the far side of the orbit reaches the target radius. It then coasts to that point: the apoapsis, which is half an orbit after the periapsis, (t_peri + T/2) mod T, or the periapsis. Burn 2 starts half a burn early and stops when the eccentricity stops falling, which leaves the orbit as round as it gets. In testing, 400 km to geostationary ends within 200 km of 35,786 km, with e < 0.01.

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

**Course corrections** (CourseCorrection.java). Twice during the coast, the autopilot searches for a small burn that makes the predicted pass land on the target. It runs the trajectory predictor with different trial burns and measures each pass on the **B-plane**: the plane through the destination at right angles to the ship's incoming asymptote, the straight line it would follow if the destination had no gravity. Where that line crosses the plane, the B-vector, moves smoothly as the burn changes, which the closest point of the bent path does not. From the ship's position **r** and velocity **v** relative to the destination at closest approach:

```math
v_\infty^2 = v^2 - \frac{2\mu}{r}, \qquad \mathbf{h} = \mathbf{r}\times\mathbf{v}, \qquad \mathbf{e} = \frac{\left(v^2 - \frac{\mu}{r}\right)\mathbf{r} - (\mathbf{r}\cdot\mathbf{v})\,\mathbf{v}}{\mu}
```

```math
\hat{\mathbf{S}} = \frac{\hat{\mathbf{e}}}{e} + \sqrt{1 - \frac{1}{e^2}}\;\hat{\mathbf{h}}\times\hat{\mathbf{e}}, \qquad \mathbf{B} = \frac{h}{v_\infty}\,\hat{\mathbf{S}}\times\hat{\mathbf{h}}
```

**Ŝ** is the incoming direction. The B-vector is split into across, in the trip's plane (normal **n**: the moon's orbit on a moon trip, the destination's orbit between planets), and over, out of it:

```math
\hat{\mathbf{T}} = \frac{\hat{\mathbf{S}}\times\mathbf{n}}{|\hat{\mathbf{S}}\times\mathbf{n}|}, \quad \hat{\mathbf{R}} = \hat{\mathbf{S}}\times\hat{\mathbf{T}}, \qquad B_T = \mathbf{B}\cdot\hat{\mathbf{T}}, \quad B_R = \mathbf{B}\cdot\hat{\mathbf{R}}
```

To swing past at the target radius r<sub>p</sub>, going round the chosen way (s = ±1), the aim is

```math
B_T = s\, r_p\sqrt{1 + \frac{2\mu}{r_p v_\infty^2}}, \qquad B_R = 0
```

First an in-plane burn (prograde, or radial between planets) is found for B<sub>T</sub> alone: the search widens until the error changes sign, then halves the range until it is under 5 km. Then a normal burn, at right angles to the orbit's plane, is added, and both are solved together with Newton's method: a normal burn also shifts the arrival time, which moves B<sub>T</sub>, so fixing one at a time would keep undoing the other. Each step measures how far 1 m/s more along each burn moves both misses (a 2 × 2 Jacobian **J**), solves **J** Δ**x** = −**f**, and halves the step while it makes the miss worse. The burn is flown with the ship pointed once along the sum of the two and held there, so it matches the instant change the search predicted.

The Moon's orbit is tilted 5° from the ship's, so the first correction on the way out is mostly a normal burn: 51 m/s normal and 2 m/s prograde in testing. The ship ends up orbiting the Moon within 2° of the Moon's own orbit plane.

**Between planets.** The autopilot counts down to the launch window. Half a parking orbit before it, it waits for the escape point, using the "leaving the Moon" formulas with the planet's own direction of motion (forwards or backwards) and the window's v∞. Then it makes three corrections:

1. once free of the planet's sphere of influence (in its plane only: on a transfer of nearly half an orbit, tilting the plane this early hardly moves the far end);
2. halfway there, with the normal burn that tilts the path into the target's orbit plane;
3. four days out.

The first two are predicted on the planet forecast, with the ship's step set like the ships' own steps (0.3% of its closest time scale). A prediction over a 30-year trip takes a few milliseconds. The last one is predicted with full gravity, moons included.

A prograde burn is not always enough between planets. The transfer runs almost alongside the target's orbit, so a speed change moves the meeting time as much as the aim, and the miss distance can bottom out short of the target. So radial burns are tried as well. Any answer the search closes on that doesn't actually land (where the closest approach jumps to a different moment) is thrown away, and the smallest burn that lands is used. Flying S1 from 400 km at full warp in testing:

| To | Trip | Corrections | Ends at | Delta-v used |
| --- | --- | --- | --- | --- |
| Mars | 228 days | 53, 806, 2.6 m/s | 163 km | 6,763 m/s |
| Venus | 145 days | 0, 920, 2.5 m/s | 279 km | 7,949 m/s |
| Mercury | 96 days | 124, 1,960, 1.6 m/s | 583 km (rounded off) | 16,465 m/s |

The middle correction is the plane change. It depends on how far off Earth's orbit plane the target is when the ship arrives: in this window Mars is 5.9 million km below it (its orbit is tilted 1.85°), so tilting into Mars's plane costs v Δi ≈ 23 km/s × 0.027 ≈ 0.6 km/s at the ideal point and 0.8 km/s halfway. Mercury's orbit is tilted 7°, so its plane change costs about 2 km/s.

**Moon trips need finer steps.** Enceladus goes round Saturn in 33 hours. At the planets' longest step, 300 s, its simulated position drifts about 70 km from the true one in a day, which is more than the 50 km capture altitude. During a trip to a moon, the autopilot caps the step at 1/5000 of the destination moon's orbit: 24 s for Enceladus, about 60 s for Europa. Moon trips take a few days, so this costs little.

**Choosing a correction.** Besides having to land, a correction is judged by the total it costs: its own Δv plus the capture burn at the other end, estimated from the predicted arrival speed v at the target radius r:

```math
\Delta v_{\text{capture}} \approx \left| v - \sqrt{\mu / r} \right|
```

A sideways nudge can hit the target on a crossing path, which arrives much faster than the gentle Hohmann arrival. Picking by correction size alone made Io to Europa cost 700 m/s extra.

| Moon trip | Trip | Ends at | Delta-v used (plan) |
| --- | --- | --- | --- |
| Io to Europa | 1.1 days | 101 km, e = 0.007 | 2,912 (2,548) m/s |
| Europa to Ganymede | 2.2 days | 129 km, e = 0.003 | 2,317 (2,180) m/s |
| Callisto to Io | 3.9 days | 179 km, e = 0.002 | 6,299 (6,015) m/s |
| Titan to Rhea | 4.5 days | 84 km, e = 0.003 | 2,729 (2,258) m/s |
| Rhea to Enceladus | 1.5 days | 98 km, e = 0.003 | 4,093 (3,508) m/s |

The extra 5 to 20% over the plan comes from leaving a small moon deep inside its planet's pull: the escape bends away from the patched-conic ideal, and the first correction (50 to 115 m/s) puts it back on course.

**Capture.** The capture burn starts half a burn before periapsis. Enceladus's sphere of influence is under 500 km across, which a ship crosses in about a minute, but the capture there takes three. So after the last correction has fixed the arrival time, the burn can start before the ship enters the sphere, pointed against its motion relative to the moon (Spacecraft.setBurnReference) instead of relative to Saturn. It stops when the orbit is bound and its eccentricity stops falling, which is as round as that burn can make it. At Mercury and Jupiter the capture takes 8 to 17 km/s, many minutes of burning against a flyby that lasts a few minutes, so the orbit comes out lopsided (at Mercury its low point was underground). If the eccentricity is still above 0.01, the autopilot rounds the orbit off, the same way as burn 2 of an altitude change. It does this at periapsis with a retrograde burn, which keeps the orbit near the target height, when periapsis is safely above the ground. Otherwise it does it at apoapsis with a prograde burn, which also lifts the low point.

**Time warp.** Each part of the trip has a share of real time (waiting 7 s, departure 4 s, coasting 33 s, capture 4 s). The warp is set so the remaining simulated time fits the remaining share:

```math
\text{warp} = \operatorname{clamp}\!\left(\frac{t_{\text{sim, remaining}}}{\max(0.5\ \text{s},\ t_{\text{real, left}})},\ 1,\ 33554432\right)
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
| Earth's wobble speed | 12.4 m/s | Around the Earth-Moon barycenter |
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
