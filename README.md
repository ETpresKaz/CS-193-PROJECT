# Orbital Simulator

This is an orbital simulator that calculates the orbit of a spaceship around the Earth and the Moon. Every body pulls on every other body, so the ship can orbit either one and the Moon's gravity shapes the ship's path.

## The Problem

I find space very fascinating, and I want to explore how computer science intersects with space. I want something that requires me to learn more about space, and incorporate it into a computer science project. Therefore I am planning to build a simple 2D spaceflight simulator that would allow a user to simulate the orbit of a spacecraft around a planet.

## How It Works

1. Math and Data
- Vector3D is an immutable 3D vector with many operations. The simulation still runs in the flat xy plane (z = 0) for now.
- Body is a class that holds a name, mass, position, velocity, and acceleration.
- CelestialBody extends Body, adding a radius.
- Spacecraft extends Body, adding a BurnMode and a heading. The heading stays fixed in space and only changes when the ship burns.

2. Physics
- Gravity (in 3D) computes the gravitational acceleration between two bodies, and totalAcceleration sums the pull from every other body.
- Spacecraft.getThrustAcceleration() turns the BurnMode into acceleration, measured relative to the body being orbited.
- Integrator advances every planet and moon together with velocity verlet (N-body), so they all pull on each other, then moves each ship through them in as many shorter steps as its orbit needs, so time can run fast without low orbits falling apart.

3. Simulation state
- World builds the planets and moons from the data file `src/main/resources/solar_system.json`: the Sun, all 8 planets, and 11 moons (the Moon, Phobos, Deimos, Io, Europa, Ganymede, Callisto, Enceladus, Rhea, Titan and Triton). Masses and radii are JPL values, and the planets start where they really were on 2000-01-01. Orbits are tilted in 3D like the real ones: the Moon by 5°, Saturn's moons by 28° in its equator, and Triton backwards at 130°. To change the world, edit the JSON; no code changes are needed.
- Simulation owns the bodies, the ships and the engine, and updates the simulation. The first celestial body (the Sun) is the top of the body hierarchy, and each other body orbits the parent it names, so new planets and moons can be added in any number. Each step it works out which body each ship is orbiting from the spheres of influence (the Moon's is about 66,000 km), and marks a ship as crashed if it hits a surface while the other ships keep flying.
- Scenarios launches the numbered ships S1 to S5 around Earth, and builds a few fixed setups the tests use. Everything uses the same solar system; only the ships differ. The solar system starts with zero total momentum so it doesn't drift.
- Trail records recent positions of the ship and the Moon so their paths can be drawn.
- OrbitalElements works out the shape of the ship's current orbit (apoapsis, periapsis, eccentricity, period) from its position and velocity relative to the body it orbits.
- HohmannTransfer calculates the two burns and the travel time needed to move between two circular orbits.
- TransferPlanner turns whatever is typed into the T search (an altitude or a body) into a full Hohmann transfer plan, including trips between planets such as Earth to Mars.
- Ephemeris forecasts where the Sun and planets (or a planet and its moons) will be, and InterplanetaryTransfer uses it to find launch windows between two planets or two moons of a planet on their real elliptical orbits, and to predict a ship's path over a trip of hours to decades in milliseconds.
- MathSheet writes the math panel: the equations behind what is on screen with the real numbers in.
- Focus holds the rules for the camera focus: the / search list, which ships are drawn, and which ship the keys fly.
- LunarTransfer plans a trip to the Moon: when to burn (the phase angle and launch window), how hard, where to aim so the ship passes 100 km above the Moon, and the capture burn to stay there.
- TrajectoryPredictor runs copies of every body forward with the engine off and draws where the ship will coast, including the Moon's pull, plus the predicted closest approach to the Moon.
- Autopilot flies the transfer planned with T (key G) for one ship (each ship can have its own). For an altitude change it burns, coasts half an orbit and circularizes. For a trip to a moon, back to its planet, to another planet, or from one moon of a planet to another it waits for the launch window, burns, makes small course corrections found by predicting the path ahead, and slows into orbit at the other end. It also sets the time warp so a trip plays out in about a minute. Autopilot holds what every trip shares (burns, capture, time warp, the math log), and each kind of trip has its own class: AltitudeAutopilot, MoonAutopilot (a planet to its moon and back) and SiblingAutopilot (planet to planet, or moon to moon).
- CourseCorrection finds each course correction by predicting the path after trial burns. It aims on the B-plane in two directions at once: beside the target at the right height (an in-plane burn), and in the target's orbit plane (a normal burn that tilts the path), solving both together with Newton's method. It works on a copy of the simulation, so in the app it runs on a background thread: simulation time holds still for the moment it takes, while the window keeps drawing and taking keys, and the burn happens at exactly the moment it was worked out for.
- TimeWarp picks the physics time step for the current time warp, growing it above 4096x so high warp stays smooth.

4. Rendering and App
- Camera converts the 3D coordinates that are in meters into screen pixels, and can zoom, follow a body, and orbit round it from any angle (drag the mouse). The view is orthographic, so sizes and the zoom mean the same at every angle.
- Renderer draws the canvas, with each planet and moon in the color from the data file (never smaller than a dot, so far planets stay visible), the ship being flown as a white triangle, other ships as blue triangles, wrecks as red crosses, and the trails as faint lines. While a ship is focused every ship on screen is drawn, so a whole fleet around a planet or moon shows; while a planet or moon is focused only ships flying an autopilot trip are.
- SimulationApp is the JavaFX entry point. The AnimationTimer runs once per frame, reading keys, updating the simulation, moving the camera, and drawing the HUD.

![Orbital Simulator architecture](docs/Orbital_Simulator.png)

Every equation the simulator uses, with the class that implements it, is in [docs/EQUATIONS.md](docs/EQUATIONS.md).


## Math panel

To the right of the view is a panel that shows the math behind what is on screen, with the real numbers put in. The window is wider to make room; the view itself is the same size as before and nothing covers it. From top to bottom it shows:

- **Autopilot:** the focused ship's last few calculations, newest first, each stamped with the time it was made. These include the launch window, the escape hyperbola, each course-correction search (how many paths it predicted and which burn it chose), and the capture and circularization burns.
- **Transfer plan:** the plan from T worked through step by step: the Hohmann ellipse and its two burns, the phase angle for a moon, or the window, escape and capture burns between planets or moons.
- **The focus:** for a ship, its orbit from its position and velocity (energy, semi-major axis, eccentricity, periapsis, apoapsis, period, sphere of influence); for a planet or moon, its surface gravity, escape speed and orbit.

## Controls

| Key | Action |
| --- | --- |
| / | Search bar: type any ship, planet or moon (it fills in as you type), Enter to focus on it |
| T | With a ship focused: transfer search bar. Type a body or an altitude to plan a Hohmann transfer |
| G | With a ship focused: the autopilot flies the transfer planned with T. Press again to cancel |
| 1 - 5 | Launch ship S1 - S5 into orbit around Earth, or bring it back to that orbit (even after a crash). Higher number, higher orbit |
| Esc | Close the search bar, or clear the transfer plan |
| W / S | Prograde / retrograde burn (only the focused ship) |
| D / A | Radial out / radial in burn (only the focused ship) |
| Q / E | Normal / anti-normal burn: tilts the orbit's plane (only the focused ship) |
| N | Focus on the next ship |
| F | Focus on the next ship or body |
| Space | Pause / resume |
| Up / Down | Double / halve time warp (1x to 33,554,432x, about a year a second) |
| Scroll, + / - | Zoom in / out |
| R | Reset zoom to fit the focus |
| P | Show / hide the focused ship's predicted path (dashed orange line) |
| Drag the mouse | Turn the camera round whatever it is focused on: sideways to swing round, up and down to tilt between looking down from above and edge-on |
| V | View from straight above again (the ecliptic seen from the north) |

The app starts with S1 in orbit. The ships' orbits around Earth are:

| Ship | Altitude | Orbit |
| --- | --- | --- |
| S1 | 400 km | where the ISS flies |
| S2 | 2,000 km | top of low Earth orbit |
| S3 | 10,000 km | medium Earth orbit |
| S4 | 20,200 km | GPS satellites |
| S5 | 35,786 km | geostationary |

Ships show up in the / search as S1, S2 and so on.

The camera is always focused on one thing. A ship is only drawn while it is focused or while its autopilot is flying a transfer, so the screen stays clear when there are many ships, and the keys only fly the focused ship. Focusing a planet or moon shows its mass, radius, distance and orbital period instead.

The transfer search (T) accepts:

- an altitude, such as `35786 km`, `500` (km) or `1500 m`: the two burns to move to a circular orbit at that height above the body the ship orbits
- a moon of that body, such as `Moon` from Earth orbit: the launch window, departure burn, where to cut the engine and the capture burn
- that body's parent, such as `Earth` from lunar orbit: the escape and capture burns to get back down
- a body orbiting the same parent, such as `Mars` from Earth orbit or `Europa` from orbit around Io: the launch window (phase angle), the escape burn from your orbit, the trip time and the capture burn

The plan stays in the top right and counts down to the window. BURN NOW lights up green when it is time. The plan is most accurate from a circular orbit.

Press G to have the autopilot fly the plan. It flies altitude changes (burn, coast half an orbit, circularize), trips to a moon, trips back down to a planet, trips from one planet to another, and trips between two moons of a planet (like Io to Europa or Rhea to Enceladus), with the same engine as the player. It also sets the time warp so a trip plays out in about a minute, even Neptune's 30 years. Between planets it waits for the launch window (up to about two years from Earth, which at full warp takes a few seconds). Moons too small to orbit, Phobos and Deimos, are refused with the reason: their gravity only beats Mars's a few km from their centers.

To tour Jupiter's moons: fly S1 to Jupiter (T, Jupiter, G), then to Io (T, Io, G), then on to Europa, Ganymede or Callisto.

The easiest way to the Moon: with S1 focused, press T, type Moon, press Enter, then press G. The autopilot ends in a 100 km lunar orbit about a minute later. To come back, press T, type Earth, Enter, G.

To fly to the Moon by hand: with S1 focused, press T, type Moon and press Enter. Time-warp until the window gets close. When it says BURN NOW, hold W until the apoapsis in the HUD reaches the "cut engine at" value. Watch the dashed predicted path and the "Closest to Moon" line to check the aim. When the ship passes closest to the Moon, burn retrograde to capture. The HUD's delta-v line shows how much the current burn and the whole flight have used.

Burn directions are relative to whichever body the ship is orbiting, shown as "Orbiting" in the HUD. If a ship hits the Earth or the Moon it is left as a wreck on the surface and the other ships keep flying; once every ship has crashed the simulation stops; press 1-5 to bring a ship back.

## Tech Stack

- Java 25 (OpenJDK)
- JavaFX 25
- Maven
- Visual Studio Code
- Git
- Github
- Markdown
- JUnit 5
- Gson (reads the solar system data file)

## Setup

#### What is needed
- JDK 25 or newer. [Java](https://www.oracle.com/java/technologies/downloads/)
- Maven 3.6.3 [Maven](https://maven.apache.org/download.cgi)

#### Check installs
- `java -version`
- `mvn -v` (make sure it shows Java 25)

#### Clone

- `git clone https://github.com/ETpresKaz/CS-193-PROJECT.git`

- `cd CS-193-PROJECT`

#### Tests (optional)

- `mvn test`

#### Run the app

- `mvn javafx:run` (the first time will take a while because it is downloading dependencies.)

#### Troubleshooting

- "invalid target release: 25" means the JDK is too old, or JAVA_HOME points to the wrong one.

-  `mvn: command not found` means Maven isn't installed or isn't on PATH.

## Demo

[Video Walkthrough](https://youtu.be/_uXKvNCvImw)

## Roadmap

- [x] Initialize the project and create a blank JavaFX window
- [x] Implement vector math and bodies
>- Vector2D.java
>- CelestialBody.java
>- Spacecraft.java
>- constants.java
>- test vector math with JUnit tests
- [x] implement Newtonian gravity
>- Gravity.java
>- test physics with JUnit tests
- [x] Implement physics engine
>- integrator.java using velocity verlet
>- simulation.java to hold the current state
>- PhysicsEngine.java to update the vectors at a fixed time step
- [x] Simple Rendering
>- SimulationApp.java to render earth as a circle and the ship as a smaller object
>- JavaFX animation timer to update the display
- [x] Spacecraft control and simulation controls
>- simple WASD controls for prograde and retrograde and radial burns
>- pause simulation and input starting controls.
- [x] polish and test
>- look for edge cases and bugs
- [x] Schedule Feature
>- Scenarios that can be loaded into the simulation
- [x] Camera
>- zoom with the scroll wheel or +/- keys
>- camera follows the ship, Earth, or Moon
- [x] The Moon and N-body gravity
>- every body pulls on every other body
>- the ship can orbit the Earth or the Moon, using the Moon's sphere of influence
>- burns, altitude, and speed are relative to the body being orbited
- [x] Hohmann transfer planner
>- orbital elements: apoapsis, periapsis, eccentricity, period
>- Hohmann transfer burns and transfer time for a chosen target altitude
- [x] Moon transfers and trajectory prediction
>- phase angle, launch window, and burn timing centered on the window
>- aim offset and capture burn for a 100 km lunar orbit
>- delta-v used per burn and in total
>- predicted coasting path with closest approach and impact warnings
- [x] Autopilot
>- Earth to Moon and Moon to Earth with one key, each over about a minute
>- automatic course corrections using the trajectory predictor
>- engine throttle so burns end on exactly the planned delta-v
- [x] Polish
>- orbit trails for the ship and the Moon
>- crash detection
>- time warp up to 65536x
>- the ship's orientation stays fixed and only changes when it burns

## Author
Ethan Kazenske
Github: ETpresKaz
ethankazenske.com