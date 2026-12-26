import interconnect from "@system.interconnect";

let conn = null;
let cb = null;

export default {
  init() {
    if (conn) return;
    conn = interconnect.instance();
    conn.onmessage = (res) => {
      let txt = res && res.data;
      if (txt && typeof txt === "object") {
        try { txt = JSON.stringify(txt); } catch (e) { txt = String(txt); }
      }
      if (cb && txt) cb(String(txt));
    };
    conn.onerror = () => {};
    conn.onclose = () => { conn = null; };
  },
  onMessage(fn) { cb = fn; },
  send(obj) {
    if (!conn) this.init();
    if (!conn) return Promise.resolve(false);
    return new Promise((resolve) => {
      try {
        conn.send({
          data: obj,
          success: () => resolve(true),
          fail: () => resolve(false),
        });
      } catch (e) {
        resolve(false);
      }
    });
  },
};
