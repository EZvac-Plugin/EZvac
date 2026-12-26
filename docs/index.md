---
title: Real heating, cooling and indoor climate for Minecraft
template: home.html
hide:
  - navigation
  - toc
---

<div class="ez-page" markdown>

## Three kinds of blocks make a system

<div class="ez-build" markdown>
<div markdown>
<svg viewBox="0 0 80 80" aria-hidden="true"><path class="s1" d="M0 0h80v80H0z"/><path class="s2" d="M0 0h20v20H0zM60 20h20v20H60zM0 60h20v20H0zM40 60h20v20H40z"/><path class="k" d="M24 24h32v32H24z"/><path class="o" d="M32 32h16v16H32z"/></svg>

### Place a dispenser

It becomes a heat pump, an air conditioner or a furnace. Build any casing you like around it.

`/hvac create heatpump`
</div>
<div markdown>
<svg viewBox="0 0 80 80" aria-hidden="true"><path class="k" d="M0 8h80v50H0z"/><path class="w" d="M36 58h8v22h-8z"/><path class="o" d="M10 20h34v10H10z"/><path class="b" d="M10 38h60v6H10z"/></svg>

### Put up a sign

It turns into a thermostat with a live screen: the temperature, the target and how long until it gets there.

`/hvac create thermostat Home 72`
</div>
<div markdown>
<svg viewBox="0 0 80 80" aria-hidden="true"><path class="v" d="M0 24h80v32H0z"/><path class="k" d="M8 32h12v16H8zM28 32h12v16H28zM48 32h12v16H48zM66 32h8v16h-8z"/></svg>

### Hang iron trapdoors

They are the vents. Click the sign, the dispenser and each vent with the link tool, and the room starts to change.

`/hvac link-tool`
</div>
</div>

New here? A [guided tutorial](getting-started.md) builds this with you in the game, in a world of its own.

## The rest of the house

<div class="ez-index" markdown>

- :material-weather-partly-snowy-rainy: **[A living climate](climate.md)**
  Every biome has its own weather, with seasons, wind, humidity and a "feels like" temperature.
- :material-pool: **[Pools and hot tubs](equipment.md)**
  Copper grates carry the heat of boilers and pool heat pumps into the water.
- :material-air-filter: **[Air you can breathe](air-quality.md)**
  Dehumidifiers, humidifiers and purifiers, with air scored as the real AQI: smoke, dust and pollen.
- :material-fridge-outline: **[Refrigeration](fridges-and-freezers.md)**
  Mini fridges, fridges, refrigerators and deep freezers, with frost.
- :material-radio-tower: **[Weather stations](weather-stations.md)**
  Towers that forecast the next seven days, next to thermometers, hygrometers and sensor hubs.
- :material-monitor-dashboard: **[Screens and a HUD](screens-and-menus.md)**
  Buttons on every device's screen, control menus, an on-screen HUD and PlaceholderAPI placeholders.
- :material-home-clock-outline: **[Houses that keep running](upgrading-and-troubleshooting.md)**
  Devices work on in unloaded chunks, even when nobody is nearby.
- :material-tune-variant: **[Your server, your rules](configuration.md)**
  Every setting is explained, and the everyday ones are in the quick settings menu.

</div>

## Addons

<div class="ez-index ez-addons" markdown>

- **[EZclimates](https://github.com/EZvac-Plugin/EZclimates)**
  Weather and climate you feel: body temperature, snow that settles, food that spoils.
- **[EZdebug+](https://github.com/EZvac-Plugin/EZdebugPlus)**
  See every system's air, leaks and links at once.
- **[MapPeek](https://github.com/EZvac-Plugin/MapPeek)**
  Weather station coverage and wind on squaremap and BlueMap.
- **[EZStats](https://github.com/colebolebole/EZStats)**
  A web dashboard to watch and control your devices. Made by Cole.

</div>

Addons are ordinary Paper plugins on EZvac's open API, and anyone can make
their own: see [The EZvac API](api.md).

<div class="ez-pair" markdown>
<div markdown>

## Safe to update

Every release is tested against save files from every earlier release,
upgrades back up your data first, and EZvac never touches a save it can't
read. Free and open source under the MIT License.

[Upgrading and backups](upgrading-and-troubleshooting.md)

</div>
<div markdown>

## In your language

EZvac can speak your players' language: set `language` in `config.yml`. Only
English is finished so far, and translators are welcome on
[Weblate](https://hosted.weblate.org/engage/ezvac/), in your browser, no
files or code needed. Questions are welcome on our
[Discord](https://discord.gg/tCedQgFFDU).

[Translations](translating.md)

[![Translation status](https://hosted.weblate.org/widget/ezvac/plugin/multi-auto.svg)](https://hosted.weblate.org/engage/ezvac/)

</div>
</div>

</div>
