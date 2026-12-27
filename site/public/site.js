// The tap demo, the example routines and the copy button. The pages work without this file.
const calm = matchMedia("(prefers-reduced-motion: reduce)");

const demo = document.querySelector(".demo");
if (demo) {
  const phone = demo.querySelector(".phone");
  const hint = demo.querySelector(".hint");
  let reading = null;

  const show = (name) => {
    for (const screen of phone.querySelectorAll("[data-screen]")) screen.hidden = screen.dataset.screen !== name;
  };

  // home: where the tag sits when nobody is moving it
  const read = (tag, home) => {
    const name = tag.querySelector(":scope > span:last-child").textContent;
    const target = phone.getBoundingClientRect();
    tag.classList.add("up");
    tag.style.transform = `translate(${target.left + target.width / 2 - home.left - home.width / 2}px, ${target.top + target.height * 0.432 - home.top - 46}px)`;
    demo.classList.add("used");
    show("read");
    hint.textContent = `Reading ${name}`;
    reading = setTimeout(() => {
      reading = null;
      show(tag.dataset.tag);
      hint.textContent = "That is all it takes. Try another.";
      putBack(tag);
    }, calm.matches ? 500 : 1500);
  };

  const putBack = (tag) => {
    tag.style.transform = "";
    tag.classList.remove("up");
  };

  for (const tag of demo.querySelectorAll(".tag")) {
    let drag = null;
    let dragged = false;

    tag.addEventListener("pointerdown", (event) => {
      dragged = false;
      if (reading || event.button) return;
      drag = { x: event.clientX, y: event.clientY, home: tag.getBoundingClientRect() };
      tag.setPointerCapture(event.pointerId);
    });

    tag.addEventListener("pointermove", (event) => {
      if (!drag) return;
      const x = event.clientX - drag.x;
      const y = event.clientY - drag.y;
      if (!dragged && Math.abs(x) + Math.abs(y) < 7) return;
      dragged = true;
      tag.classList.add("held", "up");
      tag.style.transform = `translate(${x}px, ${y}px) rotate(${Math.max(-12, Math.min(12, x / 12))}deg)`;
    });

    const drop = () => {
      if (!drag) return;
      const { home } = drag;
      drag = null;
      tag.classList.remove("held");
      if (!dragged) return;
      const box = tag.getBoundingClientRect();
      const target = phone.getBoundingClientRect();
      const x = box.left + box.width / 2;
      const y = box.top + box.height / 2;
      const near = x > target.left - 20 && x < target.right + 20 && y > target.top - 20 && y < target.bottom + 20;
      if (near && !reading) read(tag, home);
      else putBack(tag);
    };
    tag.addEventListener("pointerup", drop);
    tag.addEventListener("pointercancel", drop);

    // A tap, a click or the keyboard sends the tag over by itself.
    tag.addEventListener("click", () => {
      if (dragged) dragged = false;
      else if (!reading) read(tag, tag.getBoundingClientRect());
    });
  }
}

const routines = document.querySelectorAll("[data-routine]");
for (const button of routines) {
  button.addEventListener("click", () => {
    for (const other of routines) {
      const on = other === button;
      other.setAttribute("aria-pressed", on);
      document.getElementById(`routine-${other.dataset.routine}`).hidden = !on;
    }
  });
}

const copy = document.getElementById("copy");
if (copy) {
  copy.addEventListener("click", async () => {
    const label = copy.querySelector("span");
    try {
      await navigator.clipboard.writeText(document.getElementById("fingerprint").textContent);
      label.textContent = "Copied";
    } catch {
      label.textContent = "Select it and copy by hand";
    }
  });
}
