(() => {
  const reduce = matchMedia("(prefers-reduced-motion: reduce)").matches;
  const pt = document.documentElement.lang.startsWith("pt");

  // The PT/EN switch is remembered, so the automatic choice in <head> doesn't undo it.
  document.querySelectorAll("[data-lang]").forEach((a) =>
    a.addEventListener("click", () => {
      try {
        localStorage.setItem("lang", a.dataset.lang);
      } catch {}
    })
  );

  // Navigation gets a shadow once the page scrolls.
  const nav = document.getElementById("nav");
  const onScroll = () => nav.classList.toggle("scrolled", scrollY > 10);
  addEventListener("scroll", onScroll, { passive: true });
  onScroll();

  // Reveal on scroll, siblings slightly staggered.
  const reveal = new IntersectionObserver(
    (entries) => {
      for (const e of entries) {
        if (!e.isIntersecting) continue;
        e.target.classList.add("in");
        reveal.unobserve(e.target);
      }
    },
    { rootMargin: "0px 0px -8% 0px", threshold: 0.12 }
  );
  document.querySelectorAll("[data-reveal]").forEach((el) => {
    const siblings = [...el.parentElement.children].filter((c) => c.hasAttribute("data-reveal"));
    const i = siblings.indexOf(el);
    if (i > 0) el.style.setProperty("--d", Math.min(i, 6) * 0.08 + "s");
    reveal.observe(el);
  });

  // The hero TV leans toward the pointer.
  const heroTv = document.getElementById("heroTv");
  if (heroTv && !reduce && matchMedia("(pointer: fine)").matches) {
    const stage = heroTv.parentElement;
    addEventListener(
      "pointermove",
      (ev) => {
        const r = stage.getBoundingClientRect();
        const x = (ev.clientX - (r.left + r.width / 2)) / innerWidth;
        const y = (ev.clientY - (r.top + r.height / 2)) / innerHeight;
        heroTv.style.setProperty("--ry", (-12 + x * 12).toFixed(2) + "deg");
        heroTv.style.setProperty("--rx", (4 - y * 6).toFixed(2) + "deg");
      },
      { passive: true }
    );
  }

  // Install tabs.
  const tabs = [...document.querySelectorAll('[role="tab"]')];
  const select = (tab) => {
    for (const t of tabs) {
      const on = t === tab;
      t.setAttribute("aria-selected", String(on));
      t.tabIndex = on ? 0 : -1;
      document.getElementById(t.getAttribute("aria-controls")).hidden = !on;
    }
  };
  tabs.forEach((t, i) => {
    t.addEventListener("click", () => select(t));
    t.addEventListener("keydown", (ev) => {
      if (ev.key !== "ArrowLeft" && ev.key !== "ArrowRight") return;
      const next = tabs[(i + (ev.key === "ArrowRight" ? 1 : tabs.length - 1)) % tabs.length];
      select(next);
      next.focus();
    });
  });

  // Copy buttons.
  document.querySelectorAll(".copy-btn").forEach((b) =>
    b.addEventListener("click", async () => {
      const text = b.previousElementSibling.textContent.trim();
      try {
        await navigator.clipboard.writeText(text);
      } catch {
        const range = document.createRange();
        range.selectNodeContents(b.previousElementSibling);
        const sel = getSelection();
        sel.removeAllRanges();
        sel.addRange(range);
      }
      b.textContent = pt ? "Copiado" : "Copied";
      b.classList.add("done");
      setTimeout(() => {
        b.textContent = pt ? "Copiar" : "Copy";
        b.classList.remove("done");
      }, 1600);
    })
  );

})();
