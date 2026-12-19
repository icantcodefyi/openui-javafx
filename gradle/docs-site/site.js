(() => {
  const toggle = document.getElementById("menu-toggle");
  const backdrop = document.getElementById("sidebar-backdrop");
  const sidebar = document.getElementById("sidebar");

  function setNavOpen(open) {
    document.body.classList.toggle("nav-open", open);
    if (toggle) {
      toggle.setAttribute("aria-expanded", String(open));
    }
  }

  if (toggle) {
    toggle.addEventListener("click", () => {
      setNavOpen(!document.body.classList.contains("nav-open"));
    });
  }

  if (backdrop) {
    backdrop.addEventListener("click", () => setNavOpen(false));
  }

  document.addEventListener("keydown", (event) => {
    if (event.key === "Escape" && document.body.classList.contains("nav-open")) {
      setNavOpen(false);
      if (toggle) toggle.focus();
    }
  });

  if (sidebar) {
    sidebar.addEventListener("click", (event) => {
      if (event.target instanceof HTMLElement && event.target.closest("a")) {
        setNavOpen(false);
      }
    });
  }

  window.addEventListener("resize", () => {
    if (window.innerWidth >= 900 && document.body.classList.contains("nav-open")) {
      setNavOpen(false);
    }
  });

  // Copy buttons on fenced code blocks
  if (navigator.clipboard) {
    document.querySelectorAll("pre").forEach((pre) => {
      const code = pre.querySelector("code");
      if (!code || !pre.parentNode) return;
      const wrapper = document.createElement("div");
      wrapper.className = "code-block has-copy";
      pre.parentNode.insertBefore(wrapper, pre);
      wrapper.appendChild(pre);

      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = "code-copy";
      btn.textContent = "Copy";
      btn.setAttribute("aria-label", "Copy code");
      btn.addEventListener("click", () => {
        navigator.clipboard.writeText(code.textContent || "").then(() => {
          btn.textContent = "Copied";
          btn.classList.add("is-copied");
          window.setTimeout(() => {
            btn.textContent = "Copy";
            btn.classList.remove("is-copied");
          }, 1600);
        });
      });
      wrapper.appendChild(btn);
    });
  }

  // Highlight active section in right-hand TOC
  const tocLinks = Array.from(document.querySelectorAll(".toc-list a"));
  if (tocLinks.length > 0 && "IntersectionObserver" in window) {
    const map = new Map();
    const targets = [];
    tocLinks.forEach((link) => {
      const id = (link.getAttribute("href") || "").replace(/^#/, "");
      const heading = id ? document.getElementById(id) : null;
      if (heading) {
        map.set(heading, link);
        targets.push(heading);
      }
    });
    if (targets.length > 0) {
      let current = tocLinks[0];
      current.classList.add("is-active");
      const observer = new IntersectionObserver(
        (entries) => {
          for (const entry of entries) {
            if (entry.isIntersecting) {
              const next = map.get(entry.target);
              if (next) {
                current.classList.remove("is-active");
                next.classList.add("is-active");
                current = next;
              }
            }
          }
        },
        { rootMargin: "-64px 0px -70% 0px", threshold: 0 }
      );
      targets.forEach((el) => observer.observe(el));
    }
  }
})();
