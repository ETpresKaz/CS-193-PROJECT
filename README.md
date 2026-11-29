# Orbital Simulator

This is a orbital simulator that calculates the orbit of a spaceship around a celestial body.

## The Problem

I find space very fascinating, and I want to explore how computer science intersects with space. I want something that requires me to learn more about space, and incorporate it into a computer science project. Therefore I am planning to build a simple 2D spaceflight simulator that would allow a user to simulate the orbit of a spacecraft around a planet.

## How It Works

1. Math and Data
- Vector2D is an immutable 2D vector with many opperations.
- Body is a class that holds a name, mass, position, velocity, and acceleration.
- CelestialBody and Spacecraft extend Body, adding a radius and BurnMode respectively.

2. Physics
- Gravity computes the gravitational acceleration.
- Spacecraft.getThrustAcceleration() turns the BurnMode into acceleration.
- Integrator advances the ships state with velocity verlet.

3. Simulation state
- Simulation controls the simulation, owning the bodies, engine, and updates the simulation.
- Scenarios manages three different setups.

4. Rendering and App
- Camera converts the coordinates that are in meters into screen pixels.
- Renderer draws the canvas, with earth as a blue ball and the ship as a white triangle.
- SimulationApp is the JavaFX point. the AnimationTimer runes once per frame, reading keys, updating the simulation, and handling time steps.

![Orbital Simulator architecture](docs/Orbital_Simulator.png)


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

## Author
Ethan Kazenske
Github: ETpresKaz
ethankazenske.com