// Puts a playing video into fullscreen automatically.
// Skips muted previews, short clips and small thumbnails, and fires only once
// per video source, so exiting fullscreen with Back is respected.
(function () {
  const seen = new WeakMap();

  async function enabled() {
    try {
      return (await browser.runtime.sendNativeMessage("tvlite", { q: "autofs" })) !== false;
    } catch (e) {
      return true;
    }
  }

  function bigEnough(v) {
    const r = v.getBoundingClientRect();
    return r.width >= innerWidth * 0.3 || r.height >= innerHeight * 0.3;
  }

  // Prefer the site's player box (keeps its own controls) when it is about the video's size.
  function playerBox(v) {
    const vr = v.getBoundingClientRect();
    let target = v;
    let p = v.parentElement;
    while (p && p !== document.body && p !== document.documentElement) {
      const r = p.getBoundingClientRect();
      if (r.width <= vr.width * 1.2 + 2 && r.height <= vr.height * 1.2 + 2) {
        target = p;
        p = p.parentElement;
      } else break;
    }
    return target;
  }

  document.addEventListener("playing", async (e) => {
    const v = e.target;
    if (!(v instanceof HTMLVideoElement)) return;
    if (document.fullscreenElement) return;
    const src = v.currentSrc || v.src || "stream";
    if (seen.get(v) === src) return;
    if (v.muted || v.volume === 0) return;
    if (isFinite(v.duration) && v.duration > 0 && v.duration < 20) return;
    if (!bigEnough(v)) return;
    seen.set(v, src);
    if (!(await enabled())) return;
    try {
      await playerBox(v).requestFullscreen();
    } catch (err) {
      try { await v.requestFullscreen(); } catch (e2) {}
    }
  }, true);
})();
