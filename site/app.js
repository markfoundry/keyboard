/* Keyboard page: key presses with a preview bubble, and the looping glide demo on the hero keyboard. */
(() => {
  const kb = document.getElementById('kb');
  if (!kb) return;
  const over = kb.querySelector('#over');
  const pv = over.querySelector('.pv'), pvt = pv.querySelector('.pvt');
  let cur = null;
  const release = () => { if (cur) { cur.classList.remove('down'); cur = null; } pv.classList.remove('show'); };
  kb.addEventListener('pointerdown', (e) => {
    const k = e.target.closest('.k');
    if (!k) return;
    cur = k;
    k.classList.add('down');
    if (k.dataset.k) {
      pvt.textContent = k.dataset.k.toUpperCase();
      pv.style.transform = `translate(${k.dataset.cx}px, ${k.dataset.cy}px)`;
      pv.classList.add('show');
    }
  });
  addEventListener('pointerup', release);
  addEventListener('pointercancel', release);

  // Glide demo: draws the h-e-l-l-o trail, lifts, shows the word, fades, repeats. Runs only while on screen. Reduced motion: stays on the finished state.
  const path = over.querySelector('.trail'), finger = over.querySelector('.finger');
  const len = path.getTotalLength();
  if (matchMedia('(prefers-reduced-motion: reduce)').matches) return;
  const ease = (t) => (t < 0.5 ? 2 * t * t : 1 - Math.pow(-2 * t + 2, 2) / 2);
  const T = [0.6, 2.2, 5, 5.7, 6.8];
  let t0 = 0, run = false, id = 0, state = '';
  const set = (s) => { if (s !== state) kb.dataset.s = state = s; };
  const frame = (now) => {
    if (!run) return;
    const t = ((now - t0) / 1000) % T[4];
    if (t < T[0]) { set('idle'); path.style.strokeDashoffset = len; }
    else if (t < T[1]) {
      set('draw');
      const p = ease((t - T[0]) / (T[1] - T[0])), pt = path.getPointAtLength(len * p);
      path.style.strokeDashoffset = len * (1 - p);
      finger.style.transform = `translate(${pt.x}px, ${pt.y}px)`;
    } else if (t < T[2]) { set('done'); path.style.strokeDashoffset = 0; }
    else if (t < T[3]) set('fade');
    else set('rest');
    id = requestAnimationFrame(frame);
  };
  M.watch(kb, (a) => {
    run = a;
    cancelAnimationFrame(id);
    if (a) { path.style.strokeDasharray = len; t0 = performance.now(); state = ''; id = requestAnimationFrame(frame); }
    else { delete kb.dataset.s; state = ''; path.style.strokeDasharray = ''; path.style.strokeDashoffset = ''; }
  });
})();
