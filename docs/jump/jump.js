(() => {
  "use strict";
  const el = id => document.getElementById("jump-" + id);
  const video = el("source");
  const yours = el("yours");
  const planned = el("solake");
  const views = yours.closest(".jump-views");
  if (typeof jumpTrack === "undefined" || !yours.getContext("2d") || !video.canPlayType("video/mp4")) return;

  const fps = 20;
  const last = jumpTrack.length - 1;
  // Freeze where the highest tracked point comes closest to the top of the original.
  const apex = jumpTrack.reduce((best, entry, i) => entry[0][1] < jumpTrack[best][0][1] ? i : best, 0);
  const clamp = (v, lo, hi) => Math.max(lo, Math.min(v, hi));
  const first = jumpTrack[0][0];
  const start = [(first[0] + first[2]) / 2, (first[1] + first[3]) / 2];
  const poster = new Image();
  const time = el("time");
  time.max = last;

  let center = [...start];
  let tried = false;
  let compare = false;
  let reel = false;
  let playing = false;
  let stopAt = apex;
  let run = 0;
  let frame = 0;
  let drag;
  let failed = false;
  let clip;

  function loadClip() {
    // A local Blob remains seekable on static hosts that omit HTTP byte ranges.
    if (location.protocol === "file:") return Promise.resolve();
    if (!clip) {
      clip = fetch(video.getAttribute("src")).then(async response => {
        if (!response.ok) throw new Error("Clip unavailable");
        video.src = URL.createObjectURL(await response.blob());
      }).catch(error => {
        clip = null;
        throw error;
      });
    }
    return clip;
  }

  function userCrop() {
    const h = 1 / Number(el("zoom").value);
    const w = reel ? h * (9 / 16) ** 2 : h;
    return [clamp(center[0], w / 2, 1 - w / 2), clamp(center[1], h / 2, 1 - h / 2), w, h];
  }

  function fits(bounds, [x, y, w, h]) {
    return bounds[0] >= x - w / 2 && bounds[1] >= y - h / 2 &&
      bounds[2] <= x + w / 2 && bounds[3] <= y + h / 2;
  }

  function draw(canvas, source, [x, y, w, h]) {
    const sw = source.videoWidth || source.naturalWidth;
    const sh = source.videoHeight || source.naturalHeight;
    const width = reel ? 360 : 960;
    const height = reel ? 640 : 540;
    if (canvas.width !== width || canvas.height !== height) {
      canvas.width = width;
      canvas.height = height;
    }
    canvas.getContext("2d").drawImage(source, (x - w / 2) * sw, (y - h / 2) * sh,
      w * sw, h * sh, 0, 0, width, height);
  }

  function render() {
    if (video.seeking || (frame !== 0 && video.readyState < 2)) return;
    const source = video.readyState >= 2 ? video : poster;
    if (source === poster && !poster.naturalWidth) return;
    draw(yours, source, userCrop());
    if (compare) draw(planned, source, jumpTrack[frame][reel ? 2 : 1]);
    time.value = frame;
    time.setAttribute("aria-valuetext", (frame / fps).toFixed(2) + " seconds");
  }

  function verdict() {
    const crop = userCrop();
    const misses = jumpTrack.findIndex(([bounds]) => !fits(bounds, crop));
    if (misses === -1) return "You kept the whole jump in frame.";
    if (!fits(jumpTrack[apex][0], crop)) return "At the top of the jump, the skater crosses your frame edge.";
    return "The peak fits. Scrub " + (misses < apex ? "the approach" : "the landing") + " to see where your framing clips the skater.";
  }

  function controls() {
    views.classList.toggle("compare", compare);
    views.classList.toggle("reel", reel);
    el("planned").hidden = !compare;
    el("compare").hidden = !tried || compare;
    el("compare").classList.toggle("primary", tried && !compare);
    el("play").classList.toggle("primary", !tried || compare);
    el("format").hidden = !compare;
    el("format").setAttribute("aria-pressed", String(reel));
    el("scrub").hidden = !tried;
    el("reset").hidden = !tried && !playing;
    el("factor").textContent = Number(el("zoom").value) + "×";
    el("play").textContent = playing ? "Pause" : compare ? "Replay both" : tried ? "Replay your jump" : "Play the jump";
  }

  function describe() {
    el("result").textContent = tried ? verdict() + (compare ?
      (reel ? " Solake follows the skater in 9:16 from the same take." : " Solake follows the movement measured during rehearsal.") : "") :
      "Drag the shot to position the skater.";
  }

  function stop() {
    ++run;
    playing = false;
    video.pause();
    controls();
  }

  function seek(i) {
    frame = clamp(i, 0, last);
    time.value = frame;
    // Aim inside the frame to avoid boundary rounding during seeks.
    if (video.readyState >= 1) {
      video.currentTime = (frame + 0.25) / fps;
      // A seek can finish before the decoded picture reaches the compositor.
      video.requestVideoFrameCallback?.(() => { if (!playing) render(); });
    }
    render();
  }

  function advance(t, token) {
    if (token !== run || !playing) return;
    frame = clamp(Math.floor(t * fps + 0.001), 0, last);
    render();
    if (frame >= stopAt) {
      tried = true;
      stop();
      seek(stopAt);
      describe();
    } else schedule(token);
  }

  function schedule(token) {
    if (video.requestVideoFrameCallback) video.requestVideoFrameCallback((_, data) => advance(data.mediaTime, token));
    else requestAnimationFrame(() => advance(video.currentTime, token));
  }

  async function play(endFrame = tried ? last : apex) {
    stop();
    const token = run;
    stopAt = endFrame;
    seek(0);
    playing = true;
    controls();
    el("result").textContent = compare ? "Same jump. Watch both frame edges." : "Watch the skater as the board leaves the ground.";
    try {
      await loadClip();
      if (token !== run) return;
      await video.play();
      if (token === run) schedule(token);
    } catch {
      if (token === run && !failed) {
        stop();
        el("result").textContent = "Playback paused. Press play to try again.";
      }
    }
  }

  function reset() {
    stop();
    tried = compare = reel = false;
    center = [...start];
    el("zoom").value = "1.8";
    controls();
    seek(0);
    describe();
  }

  el("play").onclick = () => {
    if (!playing) return play();
    tried = true;
    stop();
    describe();
  };
  el("compare").onclick = () => {
    compare = true;
    play(apex);
  };
  el("format").onclick = () => {
    reel = !reel;
    controls();
    render();
    if (!playing) describe();
  };
  el("reset").onclick = reset;
  time.oninput = () => {
    const index = Number(time.value);
    stop();
    seek(index);
    describe();
  };

  function editCrop() {
    controls();
    render();
    if (!playing) describe();
  }
  el("zoom").oninput = editCrop;
  yours.onpointerdown = event => {
    if (!event.isPrimary || event.button !== 0) return;
    const [x, y, w, h] = userCrop();
    drag = {id: event.pointerId, x, y, w, h, px: event.clientX, py: event.clientY};
    yours.setPointerCapture(event.pointerId);
  };
  yours.onpointermove = event => {
    if (drag?.id !== event.pointerId) return;
    const bounds = yours.getBoundingClientRect();
    center = [clamp(drag.x - (event.clientX - drag.px) / bounds.width * drag.w, drag.w / 2, 1 - drag.w / 2),
      clamp(drag.y - (event.clientY - drag.py) / bounds.height * drag.h, drag.h / 2, 1 - drag.h / 2)];
    editCrop();
  };
  yours.onlostpointercapture = () => { drag = null; };
  yours.onkeydown = event => {
    const step = {ArrowLeft: [-1, 0], ArrowRight: [1, 0], ArrowUp: [0, -1], ArrowDown: [0, 1]}[event.key];
    if (!step) return;
    event.preventDefault();
    const [x, y, w, h] = userCrop();
    center = [clamp(x + step[0] * w * 0.04, w / 2, 1 - w / 2), clamp(y + step[1] * h * 0.04, h / 2, 1 - h / 2)];
    editCrop();
  };

  video.onseeked = render;
  video.oncanplay = render;
  video.onloadeddata = render;
  video.onended = () => {
    if (!playing) return;
    tried = true;
    stop();
    seek(stopAt);
    describe();
  };
  video.onerror = () => {
    failed = true;
    stop();
    document.querySelectorAll("#jump button, #jump input").forEach(control => control.disabled = true);
    el("result").textContent = "This clip could not load. You can still watch the full demo below.";
  };
  poster.onload = render;
  poster.src = "jump/first.jpg";
  document.getElementById("jump").hidden = false;
  document.getElementById("try-jump").hidden = false;
  controls();
})();
