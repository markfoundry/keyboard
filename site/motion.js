/*! motion.js: small hand-written motion helpers (springs, reveal, 3D tilt, magnet, rail, scroll links). MIT. No dependencies, no network. */
(() => {
  'use strict';
  const d = document, root = d.documentElement;
  const rm = matchMedia('(prefers-reduced-motion: reduce)');
  const fine = matchMedia('(hover: hover) and (pointer: fine)');
  const clamp = (v, a, b) => Math.min(b, Math.max(a, v));
  const lerp = (a, b, t) => a + (b - a) * t;
  const damp = (a, b, rate, dt) => lerp(a, b, 1 - Math.exp(-rate * dt)); // frame-rate independent smoothing
  const $$ = (s, r = d) => [...r.querySelectorAll(s)];
  const num = (v, f) => (v === undefined || v === '' || isNaN(+v) ? f : +v);
  const IO = 'IntersectionObserver' in window;
  const M = (window.M = { clamp, lerp, damp, reduced: () => rm.matches, fine: () => fine.matches });

  /* Spring: M.spring(value, onUpdate, {k, c}) -> {go(target), snap(v)}. All springs share one rAF loop that stops when settled. */
  const live = new Set();
  let raf = 0, prev = 0;
  function step(t) {
    const dt = Math.min(0.033, (t - prev) / 1000);
    prev = t;
    for (const s of live) {
      let n = Math.max(1, Math.ceil(dt / 0.008));
      const h = dt / n;
      while (n--) { s.vel += (-s.k * (s.v - s.to) - s.c * s.vel) * h; s.v += s.vel * h; }
      if (Math.abs(s.vel) < 0.002 && Math.abs(s.v - s.to) < 0.0005) { s.v = s.to; s.vel = 0; live.delete(s); }
      s.fn(s.v);
    }
    raf = live.size ? requestAnimationFrame(step) : 0;
  }
  M.spring = (v, fn, { k = 170, c = 16 } = {}) => {
    const s = {
      v, to: v, vel: 0, k, c, fn,
      go(x) { if (rm.matches) return s.snap(x); s.to = x; live.add(s); if (!raf) { prev = performance.now(); raf = requestAnimationFrame(step); } },
      snap(x) { s.v = s.to = x; s.vel = 0; live.delete(s); fn(x); },
    };
    return s;
  };

  /* Runs fn(true/false) as the element enters or leaves the viewport (and the tab shows or hides). Use it to pause loops. */
  const watch = (el, fn) => {
    let vis = !IO, on = null;
    const upd = () => { const a = vis && !d.hidden; if (a !== on) fn((on = a)); };
    if (IO) new IntersectionObserver((e) => { vis = e[e.length - 1].isIntersecting; upd(); }, { rootMargin: '80px' }).observe(el);
    d.addEventListener('visibilitychange', upd);
    upd();
  };
  M.watch = watch;

  /* Reveal: [data-reveal] gets .in once on screen. [data-stagger] sets --i on its children. [data-delay="120"] adds ms. */
  M.reveal = () => {
    $$('[data-stagger]').forEach((p) => [...p.children].forEach((c, i) => c.style.setProperty('--i', i)));
    const els = $$('[data-reveal]');
    els.forEach((e) => e.dataset.delay && e.style.setProperty('--delay', e.dataset.delay + 'ms'));
    if (rm.matches || !IO) return els.forEach((e) => e.classList.add('in'));
    const io = new IntersectionObserver((es) => es.forEach((e) => { if (e.isIntersecting) { e.target.classList.add('in'); io.unobserve(e.target); } }), { threshold: 0.1, rootMargin: '0px 0px -5% 0px' });
    els.forEach((e) => io.observe(e));
  };

  /* 3D tilt. Markup: <div data-tilt data-max="12" data-idle="1"><div data-tilt-body> <div data-z="0 40" data-depth="8"> ... </div></div></div>
     - pointer (mouse): body leans toward the pointer; layers [data-z="rest exploded"] (px along Z) separate on hover.
     - touch / pen: drag horizontally to rotate (vertical scroll still works), layers separate while held. Gentle idle float always.
     - <button data-explode-for="sceneId" aria-pressed> toggles the separation for keyboard and touch users.
     - Options on the scene: data-max (hover lean, deg), data-drag (touch drag limit, deg), data-explode (hover separation 0..1), data-pose="rx ry" (extra turn when separated),
       data-scroll-explode (separate as it scrolls past mid-screen), data-idle (float strength, 0 = off), data-nodrag (no touch drag, e.g. inside a swipe rail).
     - Reduced motion: nothing runs, the scene stays flat. Pauses offscreen and in background tabs. No device-orientation API. */
  M.tilt = (scene, o = {}) => {
    if (rm.matches) return;
    const body = scene.querySelector('[data-tilt-body]') || scene.firstElementChild;
    const layers = $$('[data-z]', scene).map((l) => { const [a = 0, b = a] = l.dataset.z.trim().split(/\s+/).map(Number); return { l, a, b, dep: num(l.dataset.depth, 0) }; });
    const max = o.max ?? num(scene.dataset.max, 12);
    const idle = o.idle ?? num(scene.dataset.idle, 1);
    const hoverEx = num(scene.dataset.explode, 0.85);
    const dmax = num(scene.dataset.drag, 40); // largest drag rotation in degrees
    const pose = (scene.dataset.pose || '0 0').trim().split(/\s+/).map(Number); // extra turn at full explode, degrees: "rx ry"
    const scrollEx = scene.hasAttribute('data-scroll-explode'); // layers also separate as the scene scrolls past the middle of the screen
    const hit = scene.closest('[data-tilt-area]') || scene;
    const toggle = scene.id && d.querySelector(`[data-explode-for="${scene.id}"]`);
    let tx = 0, ty = 0, ex = 0, cx = 0, cy = 0, ce = 0, pinned = false, drag = null, run = false, last = 0, id = 0;
    const rest = () => { tx = ty = 0; ex = pinned ? 1 : 0; };
    const frame = (t) => {
      if (!run) return;
      const dt = Math.min(0.05, (t - last) / 1000);
      last = t;
      const s = t / 1000;
      if (!idle && !scrollEx && Math.abs(cx - tx) + Math.abs(cy - ty) + Math.abs(ce - ex) < 0.002) { id = requestAnimationFrame(frame); return; } // settled: skip the writes
      let want = ex;
      if (scrollEx) { const r = scene.getBoundingClientRect(); want = Math.max(ex, 0.85 * clamp((innerHeight * 0.5 - (r.top + r.height / 2)) / (innerHeight * 0.5), 0, 1)); }
      cx = damp(cx, tx, 8, dt); cy = damp(cy, ty, 8, dt); ce = damp(ce, want, 7, dt);
      const ix = idle * Math.sin(s * 0.9) * 2, iy = idle * Math.sin(s * 0.6 + 1) * 3, iz = idle * Math.sin(s * 1.1) * 5;
      body.style.transform = `translate3d(0,${iz.toFixed(2)}px,0) rotateX(${(cx + ix + pose[0] * ce).toFixed(2)}deg) rotateY(${(cy + iy + (pose[1] || 0) * ce).toFixed(2)}deg)`;
      const nx = clamp(cy / max, -2, 2), ny = clamp(cx / max, -2, 2);
      for (const L of layers) L.l.style.transform = `translate3d(${(-nx * L.dep).toFixed(2)}px,${(ny * L.dep).toFixed(2)}px,${lerp(L.a, L.b, ce).toFixed(2)}px)`;
      id = requestAnimationFrame(frame);
    };
    watch(scene, (a) => { run = a; cancelAnimationFrame(id); if (a) { last = performance.now(); id = requestAnimationFrame(frame); } });
    hit.addEventListener('pointerenter', (e) => { if (e.pointerType === 'mouse') ex = pinned ? 1 : hoverEx; });
    hit.addEventListener('pointerleave', (e) => { if (e.pointerType === 'mouse') rest(); });
    hit.addEventListener('pointermove', (e) => {
      if (e.pointerType === 'mouse') {
        const r = hit.getBoundingClientRect();
        ty = clamp(((e.clientX - r.left) / r.width) * 2 - 1, -1, 1) * max;
        tx = -clamp(((e.clientY - r.top) / r.height) * 2 - 1, -1, 1) * max;
      } else if (drag) {
        if (!drag.on) { // a tap on a button inside the scene must still click, so capture the pointer only once it is a real horizontal drag
          if (Math.abs(e.clientX - drag.x) < 8) return;
          drag.on = true; ex = 1;
          try { hit.setPointerCapture(e.pointerId); } catch (_) {}
        }
        ty = clamp((e.clientX - drag.x) * 0.45, -dmax, dmax);
        tx = clamp(-(e.clientY - drag.y) * 0.3, -dmax * 0.55, dmax * 0.55);
      }
    });
    hit.addEventListener('pointerdown', (e) => {
      if (e.pointerType === 'mouse' || scene.hasAttribute('data-nodrag')) return;
      drag = { x: e.clientX, y: e.clientY, on: false };
    });
    const end = () => { if (drag) { drag = null; rest(); } };
    hit.addEventListener('pointerup', end);
    hit.addEventListener('pointercancel', end);
    if (toggle) toggle.addEventListener('click', () => { pinned = !pinned; toggle.setAttribute('aria-pressed', pinned); ex = pinned ? 1 : 0; });
  };

  /* Magnet: [data-magnet="0.3"] drifts toward a nearby mouse pointer (desktop only). Uses the `translate` property, so :active { transform: scale() } still works. */
  M.magnet = (el) => {
    if (!fine.matches || rm.matches) return;
    const s = num(el.dataset.magnet, 0.3);
    let x = 0, y = 0, tx = 0, ty = 0, id = 0, last = 0;
    const loop = (t) => {
      const dt = Math.min(0.05, (t - last) / 1000); last = t;
      x = damp(x, tx, 12, dt); y = damp(y, ty, 12, dt);
      el.style.translate = `${x.toFixed(2)}px ${y.toFixed(2)}px`;
      id = Math.abs(x - tx) + Math.abs(y - ty) > 0.05 ? requestAnimationFrame(loop) : 0;
    };
    addEventListener('pointermove', (e) => {
      if (e.pointerType !== 'mouse') return;
      const r = el.getBoundingClientRect(), dx = e.clientX - (r.left + r.width / 2), dy = e.clientY - (r.top + r.height / 2);
      const near = Math.hypot(dx, dy) < Math.max(r.width, r.height) / 2 + 70;
      const nx = near ? dx * s : 0, ny = near ? dy * s : 0;
      if (nx === tx && ny === ty) return;
      tx = nx; ty = ny;
      if (!id) { last = performance.now(); id = requestAnimationFrame(loop); }
    }, { passive: true });
  };

  /* Scroll variables: [data-scroll] gets --p (0 when its top enters the bottom of the screen, 1 when its bottom leaves the top). root gets --sp (page progress).
     Drive transform and opacity with calc(var(--p) ...). Do this only as a fallback or add-on to CSS scroll-driven animations. */
  M.scrollVar = () => {
    const els = $$('[data-scroll]');
    if (rm.matches) return;
    const act = new Set();
    let tick = false;
    const upd = () => {
      tick = false;
      const vh = innerHeight;
      for (const e of act) { const r = e.getBoundingClientRect(); e.style.setProperty('--p', clamp((vh - r.top) / (vh + r.height), 0, 1).toFixed(4)); }
      root.style.setProperty('--sp', clamp(scrollY / Math.max(1, root.scrollHeight - vh), 0, 1).toFixed(4));
    };
    if (IO) { const io = new IntersectionObserver((es) => { es.forEach((e) => (e.isIntersecting ? act.add(e.target) : act.delete(e.target))); upd(); }, { rootMargin: '10% 0px' }); els.forEach((e) => io.observe(e)); }
    else els.forEach((e) => act.add(e));
    addEventListener('scroll', () => { if (!tick) { tick = true; requestAnimationFrame(upd); } }, { passive: true });
    upd();
  };

  /* Rail: horizontal scroll-snap carousel. Wrapper [data-rail-wrap] holds [data-rail] (position-independent), optional [data-rail-prev], [data-rail-next], [data-rail-dots].
     Mouse users can drag; touch scrolls natively. Dots and arrows follow the scroll position. */
  M.rail = (rail) => {
    const wrap = rail.closest('[data-rail-wrap]') || rail.parentElement;
    const prev = wrap.querySelector('[data-rail-prev]'), next = wrap.querySelector('[data-rail-next]'), dots = wrap.querySelector('[data-rail-dots]');
    const items = [...rail.children];
    const padL = () => parseFloat(getComputedStyle(rail).scrollPaddingLeft) || 0;
    const go = (i) => {
      const it = items[clamp(i, 0, items.length - 1)];
      rail.scrollTo({ left: rail.scrollLeft + it.getBoundingClientRect().left - rail.getBoundingClientRect().left - padL(), behavior: rm.matches ? 'auto' : 'smooth' });
    };
    const cur = () => {
      if (rail.scrollLeft + rail.clientWidth >= rail.scrollWidth - 4) return items.length - 1;
      const x = rail.getBoundingClientRect().left + padL();
      let best = 0, bd = 1e9;
      items.forEach((it, i) => { const dd = Math.abs(it.getBoundingClientRect().left - x); if (dd < bd) { bd = dd; best = i; } });
      return best;
    };
    const btns = dots ? items.map((_, i) => { const b = d.createElement('button'); b.type = 'button'; b.setAttribute('aria-label', 'Show item ' + (i + 1)); b.addEventListener('click', () => go(i)); dots.append(b); return b; }) : [];
    const upd = () => {
      const i = cur();
      btns.forEach((b, j) => (j === i ? b.setAttribute('aria-current', 'true') : b.removeAttribute('aria-current')));
      if (prev) prev.disabled = rail.scrollLeft <= 2;
      if (next) next.disabled = rail.scrollLeft + rail.clientWidth >= rail.scrollWidth - 2;
    };
    let t = 0;
    rail.addEventListener('scroll', () => { if (!t) t = requestAnimationFrame(() => { t = 0; upd(); }); }, { passive: true });
    addEventListener('resize', upd);
    if (prev) prev.addEventListener('click', () => go(cur() - 1));
    if (next) next.addEventListener('click', () => go(cur() + 1));
    let down = false, moved = false, sx = 0, sl = 0;
    rail.addEventListener('pointerdown', (e) => { if (e.pointerType !== 'mouse' || e.button) return; down = true; moved = false; sx = e.clientX; sl = rail.scrollLeft; });
    addEventListener('pointermove', (e) => { if (!down) return; const dx = e.clientX - sx; if (Math.abs(dx) > 5) { moved = true; rail.classList.add('drag'); } if (moved) rail.scrollLeft = sl - dx; });
    addEventListener('pointerup', () => { if (down) { down = false; rail.classList.remove('drag'); } });
    rail.addEventListener('click', (e) => { if (moved) { e.preventDefault(); e.stopPropagation(); moved = false; } }, true);
    upd();
  };

  /* Bar: <nav data-bar="#hero-cta"> gets .show once the trigger element has scrolled above the top of the screen. Hide it on desktop in CSS. */
  M.bar = () => $$('[data-bar]').forEach((b) => {
    const t = d.querySelector(b.dataset.bar);
    if (!t || !IO) return b.classList.add('show');
    new IntersectionObserver((e) => b.classList.toggle('show', !e[0].isIntersecting && e[0].boundingClientRect.top < 0)).observe(t);
  });

  const init = () => {
    M.reveal();
    $$('[data-tilt]').forEach((e) => M.tilt(e));
    $$('[data-magnet]').forEach((e) => M.magnet(e));
    $$('[data-rail]').forEach(M.rail);
    M.scrollVar();
    M.bar();
  };
  d.readyState === 'loading' ? d.addEventListener('DOMContentLoaded', init) : init();
})();
