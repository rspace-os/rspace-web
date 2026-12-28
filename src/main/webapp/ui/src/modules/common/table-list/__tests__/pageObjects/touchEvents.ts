import type { Point } from "./layoutReads";

function touch(target: EventTarget, point: Point): Touch {
  const init: TouchInit = {
    identifier: 1,
    target,
    clientX: point.x,
    clientY: point.y,
    screenX: point.x,
    screenY: point.y,
    pageX: point.x,
    pageY: point.y,
    radiusX: 1,
    radiusY: 1,
    rotationAngle: 0,
    force: 1,
  };
  return init as Touch;
}

function fallbackTouchEvent(): typeof TouchEvent {
  const fallback = class extends Event {} as unknown as typeof TouchEvent;
  Object.defineProperty(window, "TouchEvent", { configurable: true, value: fallback });
  return fallback;
}

/** dnd-kit's TouchSensor needs touchstart/touchmove, which user-event and Playwright's tap-only touchscreen never send. */
export function touchEvent(type: string, target: EventTarget, point: Point): TouchEvent {
  const contact = touch(target, point);
  const ending = type === "touchend" || type === "touchcancel";
  let TouchEventConstructor = window.TouchEvent;
  if (!TouchEventConstructor) {
    TouchEventConstructor = fallbackTouchEvent();
  }
  let event: TouchEvent;
  try {
    event = new TouchEventConstructor(type, { bubbles: true, cancelable: true });
  } catch {
    TouchEventConstructor = fallbackTouchEvent();
    event = new TouchEventConstructor(type, { bubbles: true, cancelable: true });
  }
  Object.defineProperties(event, {
    touches: { value: ending ? [] : [contact] },
    targetTouches: { value: ending ? [] : [contact] },
    changedTouches: { value: [contact] },
  });
  return event;
}
