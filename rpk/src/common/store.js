import storage from "@system.storage";
import { randomId } from "./util.js";

let installIdPromise = null;

export default {
  get(key, def) {
    return new Promise((resolve) => {
      storage.get({
        key,
        success: (v) => resolve(v === null || v === undefined || v === "" ? def : v),
        fail: () => resolve(def),
      });
    });
  },
  getJSON(key, def) {
    return this.get(key, null).then((v) => {
      if (v === null || v === undefined) return def;
      try {
        return JSON.parse(v);
      } catch (e) {
        return def;
      }
    });
  },
  set(key, val) {
    return new Promise((resolve) => {
      storage.set({
        key,
        value: String(val),
        success: () => resolve(true),
        fail: () => resolve(false),
      });
    });
  },
  setJSON(key, obj) {
    return this.set(key, JSON.stringify(obj));
  },
  // 确保安装实例 ID 已生成并落盘；同进程内并发调用共享同一个 Promise，不会生成两个 ID。
  ensureInstallId() {
    if (installIdPromise) return installIdPromise;
    const self = this;
    installIdPromise = self.get("installId", "").then((id) => {
      if (id) return id;
      const nid = randomId();
      return self.set("installId", nid).then(() => nid);
    });
    return installIdPromise;
  },
  remove(key) {
    return new Promise((resolve) => {
      storage.delete({
        key,
        success: () => resolve(true),
        fail: () => resolve(false),
      });
    });
  },
};
