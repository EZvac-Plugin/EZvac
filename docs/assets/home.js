// The front page's house. A toy version of what EZvac does, sped up: the outside
// pulls the room its way, faster through an open door, and the heat pump pushes back.
(function () {
  var OUTSIDE = { spring: 61, summer: 88, autumn: 52, winter: 24 };
  var POWER = 5, WALLS = 0.03, DOOR = 0.17; // degrees a second, and how leaky each is
  var stop = null;

  function start() {
    if (stop) stop();
    stop = null;
    var hero = document.getElementById("ez-hero");
    if (!hero) return;
    var $ = function (id) { return document.getElementById(id); };
    var state = { room: 58, target: 72, season: "winter", open: false, celsius: false };
    var calm = matchMedia("(prefers-reduced-motion: reduce)").matches;
    var last = 0, frame = 0, visible = true, said = "";

    function degrees(f, digits) {
      return (state.celsius ? (f - 32) / 1.8 : f).toFixed(digits) + (state.celsius ? "°C" : "°F");
    }

    function step(seconds) {
      var leak = (OUTSIDE[state.season] - state.room) * (state.open ? DOOR : WALLS);
      var want = (state.target - state.room) * 2 - leak;
      state.push = Math.max(-POWER, Math.min(POWER, want));
      state.room += (leak + state.push) * seconds;
    }

    function draw() {
      var gap = state.target - state.room, near = Math.abs(gap) < 0.4;
      var mode = near ? "holding" : gap > 0 ? "heating" : "cooling";
      var blowing = Math.abs(state.push) < 0.25 ? "off" : state.push > 0 ? "warm" : "cool";
      if (hero.dataset.mode !== mode) hero.dataset.mode = mode;
      if (hero.dataset.air !== blowing) hero.dataset.air = blowing;
      $("ez-temp").textContent = degrees(state.room, 1);
      $("ez-mode").textContent = mode.charAt(0).toUpperCase() + mode.slice(1);
      // Blue below the comfortable range, orange above it, clear inside.
      var off = state.room - 71;
      $("ez-tint").style.fill = off < 0 ? "var(--ez-blue)" : "var(--ez-orange)";
      $("ez-tint").style.fillOpacity = Math.min(0.62, Math.max(0, Math.abs(off) - 2) / 32).toFixed(3);
      var losing = state.open && !near && Math.abs(leakNow()) > POWER;
      var say = losing ? "The room leaks faster than the heat pump can keep up. Shut the door."
        : state.open && near ? "The door is open, so the heat pump works harder to hold it."
        : mode === "holding" ? "The room is at its target. The heat pump only makes up what leaks out."
        : mode === "heating" ? "The heat pump is warming the room." : "The heat pump is cooling the room.";
      if (say !== said) $("ez-say").textContent = said = say;
    }
    function leakNow() { return (OUTSIDE[state.season] - state.room) * (state.open ? DOOR : WALLS); }

    function settings() {
      hero.dataset.season = state.season;
      hero.dataset.door = state.open ? "open" : "shut";
      $("ez-out").textContent = degrees(OUTSIDE[state.season], 0);
      $("ez-target").textContent = degrees(state.target, 0);
      $("ez-set").textContent = "Set to " + degrees(state.target, 0);
      $("ez-door").textContent = state.open ? "Shut the door" : "Open the door";
      $("ez-door").setAttribute("aria-pressed", String(state.open));
      $("ez-units").textContent = state.celsius ? "Use °F" : "Use °C";
      if (calm) for (var i = 0; i < 600; i++) step(0.1); // no motion: show where it settles
      draw();
    }

    function tick(now) {
      frame = 0;
      step(Math.min(0.1, (now - (last || now)) / 1000));
      last = now;
      draw();
      run();
    }
    function run() {
      if (!frame && visible && !calm && hero.isConnected) frame = requestAnimationFrame(tick);
    }

    var watcher = new IntersectionObserver(function (seen) {
      visible = seen[0].isIntersecting;
      hero.classList.toggle("ez-away", !visible);
      last = 0;
      run();
    });
    watcher.observe(hero);
    stop = function () { watcher.disconnect(); cancelAnimationFrame(frame); };

    // The browser may bring back an earlier choice on reload: start from the page's own.
    $("ez-panel").reset();
    $("ez-panel").addEventListener("submit", function (e) { e.preventDefault(); });
    $("ez-panel").addEventListener("change", function (e) {
      if (e.target.name === "season") { state.season = e.target.value; settings(); }
    });
    function turn(by) { state.target = Math.max(60, Math.min(85, state.target + by)); settings(); }
    $("ez-up").addEventListener("click", function () { turn(1); });
    $("ez-down").addEventListener("click", function () { turn(-1); });
    function door() { state.open = !state.open; settings(); }
    $("ez-door").addEventListener("click", door);
    $("ez-door-art").addEventListener("click", door);
    $("ez-units").addEventListener("click", function () { state.celsius = !state.celsius; settings(); });
    step(0);
    settings();
  }

  // Material's instant navigation swaps pages without reloading: run on each one.
  if (window.document$) window.document$.subscribe(start);
  else document.addEventListener("DOMContentLoaded", start);
})();
