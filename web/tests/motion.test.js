import { cameraFrames, cardLight, previewChange, previewFrames, transitionFaces } from "../js/motion.js";
import { assertEqual, assertTrue, test } from "./harness.js";

const area = { width: 400, height: 700, cx: 200, cy: 350 };

test("card tilt is neutral at center and limited at the corners", () => {
  const rect = { left: 40, top: 20, width: 160, height: 200 };
  assertEqual(cardLight(rect, 120, 120), { pitch: 0, yaw: 0, lightX: 50, lightY: 50 });
  assertEqual(cardLight(rect, -3, -5), { pitch: 5, yaw: -5, lightX: 5, lightY: 5 });
  assertEqual(cardLight(rect, 999, 999), { pitch: -5, yaw: 5, lightX: 95, lightY: 95 });
  assertTrue(cardLight({ ...rect, width: 500 }, 540, 120).yaw < 5);
});

test("a retry or full-size replacement keeps the existing card in place", () => {
  const current = { id: "a", index: 3, back: false };
  assertEqual(previewChange(null, current), "enter");
  assertEqual(previewChange(current, { ...current, index: 4 }), null);
  assertEqual(previewChange(current, { ...current, back: true }), "toBack");
  assertEqual(previewChange({ ...current, back: true }, current), "toFront");
  assertEqual(previewChange(current, { id: "b", index: 7, back: true }), "next");
  assertEqual(previewChange(current, { id: "c", index: 0, back: false }), "previous");
});

test("each side of a 3D flip stays exactly half a turn from the other", () => {
  for (const [change, direction] of [["toFront", -1], ["toBack", 1]]) {
    const { incoming, outgoing } = previewFrames(change, area);
    const angles = (frames) => frames.map(({ transform }) => Number(transform.match(/rotateY\((-?[\d.]+)deg\)/)[1]));
    const front = angles(outgoing);
    const back = angles(incoming);
    assertEqual([front[0], front.at(-1)], [0, -180 * direction]);
    assertEqual([back[0], back.at(-1)], [180 * direction, 0]);
    for (const [index, angle] of back.entries()) assertEqual(angle - front[index], 180 * direction);
  }
});

test("preview starts at its visible tile and reverses travel for previous vs next", () => {
  const tile = { left: 40, top: 100, bottom: 250, width: 100, height: 150 };
  const size = { width: 400, height: 600 };
  const entry = previewFrames("enter", area, tile, size);
  assertTrue(entry.incoming[0].transform.startsWith("translate(-110px, -175px) scale(0.25)"));
  const offscreen = previewFrames("enter", area, { ...tile, top: 800 }, size);
  assertEqual(offscreen, previewFrames("enter", area, null, size));
  const next = previewFrames("next", area);
  const previous = previewFrames("previous", area);
  assertEqual(next.incoming[0], previous.outgoing[1]);
  assertEqual(next.outgoing[1], previous.incoming[0]);
});

test("rotation travels clockwise even when crossing 360°, zoom starts from the previous pan", () => {
  const before = { scale: 2, x: 48, y: 60 };
  const rotated = cameraFrames(before, { scale: .5, x: 0, y: 0 }, { area, width: 400, height: 240 });
  assertEqual(rotated.incoming[0].transform, "translate(48px, 60px) rotate(-90deg) scale(4)");
  const zoomed = cameraFrames(before, { scale: 4, x: 96, y: 120 });
  assertEqual(zoomed.incoming[0].transform, "translate(0px, 0px) rotate(0deg) scale(0.5)");
});

test("a turning or flipping card stays between the preview controls even on a wide screen", () => {
  for (const viewport of [{ width: 1256, height: 706 }, { width: 340, height: 588 }, { width: 3816, height: 2016 }]) {
    for (const aspect of [159 / 250, 250 / 159]) {
      const height = Math.min(viewport.height, viewport.width / aspect);
      const width = height * aspect;
      const before = { x: 0, y: 0, scale: Math.min(viewport.width / height, viewport.height / width) };
      const after = { x: 0, y: 0, scale: 1 };
      const rotation = cameraFrames(before, after, { width, height, area: viewport });
      const flip = previewFrames("toBack", viewport);
      for (const [frames, isFlip] of [[rotation.incoming, false], [flip.outgoing, true]]) {
        const values = frames.map(({ transform }) => transform.match(/[-.0-9]+/g).map(Number));
        // Sample between keyframes too. At most 2px of the 8px inset may be used.
        for (let i = 1; i < values.length; i++) {
          for (const fraction of [0, .25, .5, .75, 1]) {
            const [depth, roll, angle, scale] = values[i - 1].map((v, j) => v + fraction * (values[i][j] - v));
            const z = Math.abs(isFlip ? roll : angle) * Math.PI / 180;
            const y = isFlip ? Math.abs(angle) * Math.PI / 180 : 0;
            const projection = isFlip ? scale / (1 - width * scale * Math.sin(y) / (2 * depth)) : scale;
            const faceWidth = width * Math.abs(Math.cos(y));
            assertTrue((Math.cos(z) * faceWidth + Math.sin(z) * height) * projection <= viewport.width + 4);
            assertTrue((Math.sin(z) * faceWidth + Math.cos(z) * height) * projection <= viewport.height + 4);
          }
        }
      }
    }
  }
});

test("interrupting a flip retires exactly one old layer and cancels its glint", () => {
  const calls = [];
  const surface = (name) => ({
    animate() { return { cancel: () => calls.push(name) }; },
    remove() { calls.push("removed " + name); },
  });
  const current = { el: surface("current"), foil: surface("glint") };
  const stop = transitionFaces(current, { el: surface("old") }, previewFrames("toBack", area));
  if (globalThis.matchMedia?.("(prefers-reduced-motion: reduce)").matches) {
    assertEqual(stop, null);
    assertEqual(calls, ["removed old"]);
    return;
  }
  stop();
  stop();
  assertEqual(calls, ["removed old", "current", "old", "glint"]);
});

test("without animation support the new side is usable immediately", () => {
  let removed = false;
  const previous = { el: { remove() { removed = true; } } };
  const stop = transitionFaces({ el: {} }, previous, previewFrames("next", area));
  assertEqual(stop, null);
  assertTrue(removed);
});
