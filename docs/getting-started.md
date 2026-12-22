# Getting started

This page takes you from installing EZvac to a room that heats and cools on
its own. It takes about five minutes in game.

## Install

You need Paper or Purpur for Minecraft **26.1 to 26.3**, on Java 25 (Paper's
own requirement). Minecraft 1.21.x on Java 21 still works in BETA 1.x, with a
warning, but BETA 2.x will drop it.

1. Download the latest `EzVac-….jar` from
   [Modrinth](https://modrinth.com/plugin/ezvac-plugin) or
   [GitHub releases](https://github.com/EZvac-Plugin/EZvac/releases/latest) and put it in your server's
   `plugins` folder.
2. Start the server. EZvac writes `plugins/EZvac/config.yml` and logs a line
   such as `EZvac enabled: 0 thermostat(s), ...`.
3. In game, `/hvac help` lists the commands you can use.

To follow the building steps below, you'll need `ezvac.admin`. Operators
have it by default. Everyone gets `ezvac.use` to take readings and use
devices. If your server has a [building addon](api.md#letting-players-build),
it may offer its own way to build and link devices without op.
See [Commands and permissions](commands.md#permissions).

## The setup

On a new install, the first operator to join gets a chat prompt. Choose
**[Set up]**, **[Later]** or **[Don't ask again]**. The nine setup pages cover °F or °C, wind speeds, the HUD for new
players (and its title), update news, backups, anonymous statistics and the
official addons. Each choice applies at once, and every one can be changed
later in `/hvac quicksettings`. `/hvac setup` runs it again any time.

## The tutorial

The setup's last page offers **Build your first system**, and
`/hvac tutorial` starts the guided build any time. It takes you to a little hut
on a floating platform in a separate world. You start in creative mode with all
the items you need. Glowing blocks show where each part goes.

1. a dispenser beside the hut, facing up;
2. `/hvac create heatpump` on it;
3. a sign on the inside of the hut's wall, and `/hvac create thermostat`;
4. four iron trapdoors under the ceiling, the vents;
5. linking them all with the link tool;
6. the casing around the heat pump, in any blocks you like.

Each step chimes when it's done. Stay as long as you like afterwards; leave
with **[Back to my world]** or `/hvac tutorial leave`, and you're back where
you were with your inventory and game mode. Your things are kept on disk
meanwhile, so leaving the server or a restart loses nothing. The tutorial
world is deleted 10 seconds after its last player leaves, so each tutorial
starts fresh. The rest of this page is the same build, written out.

The tutorial is basic for now: one heat pump, one thermostat and four vents.
It will be expanded to more devices over time, such as pools, air purifiers,
humidifiers and dehumidifiers, fridges and deep freezers.

## Your first system

A **system** is a thermostat, the equipment that heats or cools, and the vents
that blow the air into a room. You put them together with the **link tool**:
select the thermostat, then click everything that belongs to it.

### 1. A room

Any closed room works. Doors and trapdoors pass air when they are open and stop
it when they are closed, and carpets let air through, so a carpeted floor is
still part of the room. See [Vents and airflow](airflow.md).

### 2. The heat pump

A heat pump is a **dispenser** in a closed casing. While it runs it puts a
block of water in the cell it faces, so that cell has to be boxed in or it
spills. The usual build is a 3×3×3 cube, three layers of 3×3: the dispenser
goes in the middle of the **bottom** layer, facing up, and the water appears in
the middle of the layer above it.

```text
 bottom layer:              middle layer:              top layer:

 [casing][casing][casing]   [casing][casing][casing]   [casing][casing][casing]
 [casing][ disp ][casing]   [casing][ water][casing]   [casing][casing][casing]
 [casing][casing][casing]   [casing][glass ][casing]   [casing][casing][casing]

 disp: the dispenser, facing up
 water: left empty; the water appears there while it runs
 glass: optional, any side of the middle layer, to watch it
```

![A heat pump casing](images/equipment-casing.webp)

That cube is the ideal template, not a rule: style it however you like.
Heat pumps, air conditioners and furnaces are all this same dispenser; only
the command you create it with differs.

The casing doesn't have to touch the room: the room is reached through vents,
linked in step 4. Look at the dispenser and run:

```text
/hvac create heatpump
```

A finished casing hides the dispenser, so create it, and link it in step 4,
before you put the last casing block on (or leave the glass window out until
then): EZvac needs to see the dispenser for both.

More on every kind of equipment, and on the casing, in
[Equipment and thermostats](equipment.md).

### 3. The thermostat

Put a sign anywhere you like, look at it, and run:

```text
/hvac create thermostat Home 72
```

`Home` is the thermostat's name, and `72` the target (72 °F if you leave it
out). Looking at a **button on a wall** instead makes a **mini thermostat**: the
same thermostat, with a small display on the button. Names don't have to be unique: every house on the server can have a
Home. Temperatures are in °F unless the server uses Celsius (`units: C`);
`72F` or `22C` always works. The sign shows the room temperature, what the
system is doing, the target and how long until it gets there:

```text
EZvac | Home
68.4 F | HEAT
Set 72.0 F | 100%
ETA 0:52 | 1/1
```

### 4. Link it together

Vents are **iron trapdoors** in the room. Get the link tool:

```text
/hvac link-tool
```

1. Right-click the thermostat sign to select it.
2. Right-click the heat pump's dispenser to link it.
3. Right-click each iron trapdoor in the room to link it as a vent. A system
   needs at least one vent to start: without one, its screen says
   "Needs a vent".
4. Sneak-right-click anything to unlink it again.

If you're holding the tool with a thermostat selected when you create
equipment or a sign, it's linked straight away.

Air spreads from each vent through the room: full strength for 15 blocks of
airflow, fading out by 30.

One ★★★ heat pump is enough for **1,860 blocks of air**, a floor of about
465 blocks, 4 blocks high. A bigger build needs more units, or it heats and
cools more slowly and its thermostat says **Undersized**. See
[Sizing](equipment.md#sizing).

### 5. Check it

- Stand in the room and run `/hvac temperature` to read the temperature,
  humidity and which system reaches you.
- Look at the thermostat and run `/hvac info` to see how big the room is
  and whether it has enough units.
- `/hvac hud` keeps the climate where you stand on screen. See
  [HUD and placeholders](hud-and-placeholders.md).
- To change the target, right-click the thermostat sign and use its menu, or
  look at it and run `/hvac thermostat set 70`.
- To switch the whole system off, sneak-right-click the thermostat sign; do it
  again to switch it back on.

## Next

- Cooling only, or a furnace for heat: [Equipment and thermostats](equipment.md)
- Heating or cooling a pool: [Vents and airflow](airflow.md#water-systems-pools)
- Drying a basement or adding moisture: [Dehumidifiers and humidifiers](dehumidifiers-and-humidifiers.md)
- Thermometers and remote sensors: [Sensors and readings](sensors.md)
- How weather and humidity work: [Climate](climate.md)
