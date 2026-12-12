/**
 * Generic message channel between the page and the IDE, so features (e.g. review comments) can
 * talk to the IDE without a JCEF query each.
 *
 * - Page -> IDE: `post(type, payload)` sends JSON text `{type, payload}` through `postHostMessage`.
 * - IDE -> page: the IDE calls `receive(type, json)`; handlers registered with `on(type, fn)` get
 *   the parsed payload. Messages without a handler are ignored.
 */
export function createHostChannel(postHostMessage) {
  const handlers = new Map();
  return {
    post(type, payload = {}) {
      if (postHostMessage) postHostMessage(JSON.stringify({ type, payload }));
    },
    on(type, handler) {
      if (!handlers.has(type)) handlers.set(type, []);
      handlers.get(type).push(handler);
    },
    receive(type, json) {
      const list = handlers.get(type);
      if (!list) return;
      let payload;
      try {
        payload = JSON.parse(json);
      } catch (e) {
        console.error(`[Markit] Malformed host message "${type}"`, e);
        return;
      }
      list.forEach((handler) => handler(payload));
    },
  };
}
