# Orbital Simulator

This is an orbital simulator that calculates the orbit of a spaceship around the Earth and the Moon. Every body pulls on every other body, so the ship can orbit either one and the Moon's gravity shapes the ship's path.

## The Problem

I find space very fascinating, and I want to explore how computer science intersects with space. I want something that requires me to learn more about space, and incorporate it into a computer science project. Therefore I am planning to build a simple 2D spaceflight simulator that would allow a user to simulate the orbit of a spacecraft around a planet.

## How It Works

1. Math and Data
- Vector2D is an immutable 2D vector with many opperations.
- Body is a class that holds a name, mass, position, velocity, and acceleration.
- CelestialBody extends Body, adding a radius.
- Spacecraft extends Body, adding a BurnMode and a heading. The heading stays fixed in space and only changes when the ship burns.

2. Physics
- Gravity computes the gravitational acceleration between two bodies, and totalAcceleration sums the pull from every other body.
- Spacecraft.getThrustAcceleration() turns the BurnMode into acceleration, measured relative to the body being orbited.
- Integrator advances every body together with velocity verlet (N-body), so the Earth, Moon, and ship all affect each other.

3. Simulation state
- Simulation owns the bodies and the engine, and updates the simulation. Each step it works out which body the ship is orbiting using the Moon's sphere of influence (about 66,000 km), and stops if the ship hits a surface.
- Scenarios builds five different setups. The Earth-Moon scenarios start with zero total momentum so the system doesn't drift.
- Trail records recent positions of the ship and the Moon so their paths can be drawn.
- OrbitalElements works out the shape of the ship's current orbit (apoapsis, periapsis, eccentricity, period) from its position and velocity relative to the body it orbits.
- HohmannTransfer calculates the two burns and the travel time needed to move between two circular orbits.
- LunarTransfer plans a trip to the Moon: when to burn (the phase angle and launch window), how hard, where to aim so the ship passes 100 km above the Moon, and the capture burn to stay there.
- TrajectoryPredictor runs copies of every body forward with the engine off and draws where the ship will coast, including the Moon's pull, plus the predicted closest approach to the Moon.
- Autopilot flies a whole trip to the Moon or back to Earth by itself: it waits for the right moment, burns, makes small course corrections found with the trajectory predictor, and slows into orbit at the other end. It also sets the time warp so a trip plays out in about a minute.
- TimeWarp picks the physics time step for the current time warp, growing it above 4096x so high warp stays smooth.

4. Rendering and App
- Camera converts the coordinates that are in meters into screen pixels, and can zoom and follow a body.
- Renderer draws the canvas, with Earth as a blue ball, the Moon as a grey ball, the ship as a white triangle, and the trails as faint lines.
- SimulationApp is the JavaFX entry point. The AnimationTimer runs once per frame, reading keys, updating the simulation, moving the camera, and drawing the HUD.

![Orbital Simulator architecture](docs/Orbital_Simulator.png)

Every equation the simulator uses, with the class that implements it, is in [docs/EQUATIONS.md](docs/EQUATIONS.md).


## Controls

| Key | Action |
| --- | --- |
| W / S | Prograde / retrograde burn |
| D / A | Radial out / radial in burn |
| Space | Pause / resume |
| Up / Down | Double / halve time warp (1x to 65536x) |
| Scroll, + / - | Zoom in / out |
| R | Reset zoom |
| F | Cycle camera target (ship, Earth, Moon) |
| [ / ] | Lower / raise the Hohmann planner's target altitude |
| T | Switch the planner between orbit-to-orbit and Moon transfer |
| P | Show / hide the predicted path (dashed orange line) |
| 8 | Autopilot: fly to the Moon (from Earth orbit). Press again to cancel |
| 9 | Autopilot: fly back to Earth (from lunar orbit). Press again to cancel |
| 1 | Scenario: low Earth orbit |
| 2 | Scenario: elliptical orbit |
| 3 | Scenario: high orbit |
| 4 | Scenario: Earth and Moon (ship in low Earth orbit) |
| 5 | Scenario: lunar orbit (ship in 100 km orbit around the Moon) |

The HUD shows the current orbit's apoapsis and periapsis. The Hohmann transfer planner in the top right shows the burns needed to reach the target altitude: burn 1 right now, then burn 2 after the listed transfer time. The plan is most accurate when the orbit is circular, or when the ship is at its periapsis or apoapsis.

The easiest way to the Moon: load scenario 4 and press 8. The autopilot ends in a 100 km lunar orbit about a minute later; press 9 to bring the ship back to a 400 km Earth orbit.

To fly to the Moon by hand: load scenario 4, press T for the Moon planner, and time-warp until "Start burn in" gets close. When it says BURN PROGRADE NOW, hold W until the apoapsis in the HUD reaches the "cut engine at" value. Watch the dashed predicted path and the "Closest to Moon" line to check the aim. When the ship passes closest to the Moon, burn retrograde to capture. The HUD's delta-v line shows how much the current burn and the whole flight have used.

Burn directions are relative to whichever body the ship is orbiting, shown as "Orbiting" in the HUD. If the ship hits the Earth or the Moon the simulation stops; press 1-5 to restart.

## Tech Stack

- Java 25 (OpenJDK)
- JavaFX 25
- Maven
- Visual Studio Code
- Git
- Github
- Markdown
- JUnit 5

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