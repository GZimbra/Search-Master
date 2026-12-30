/* Roda dentro da página (mundo MAIN) e avisa quando ela usa recursos que identificam o aparelho ou
 * acessam dados sensíveis. Só conta chamadas: nunca muda o resultado. Proxy preserva a assinatura
 * nativa das funções, então o site continua funcionando igual. A página pode falsificar este aviso;
 * quem recebe trata como dado não confiável. */
(function () {
  "use strict";
  const seen = new Map();
  let timer = 0;
  const post = typeof window.chrome === "object" && window.chrome && window.chrome.webview
    ? (function (webview) { const send = webview.postMessage.bind(webview); return (list) => send({ sm: "probe", list }); })(window.chrome.webview)
    : (list) => window.dispatchEvent(new CustomEvent("sm-probe", { detail: JSON.stringify(list) }));
  const flush = () => {
    timer = 0;
    const list = [];
    for (const [api, item] of seen) {
      if (item.pending) list.push({ api, count: item.pending, by: item.by });
      item.pending = 0;
    }
    if (list.length) try { post(list); } catch (_) { /* página fechando */ }
  };
  const later = window.setTimeout.bind(window);
  const caller = () => {
    const lines = String(new Error().stack || "").split("\n");
    for (const line of lines) {
      const m = /(https?:\/\/[^\s)]+?):\d+(?::\d+)?\)?$/.exec(line);
      if (m) return m[1].slice(0, 300);
    }
    return "";
  };
  const hit = (api) => {
    let item = seen.get(api);
    if (!item) seen.set(api, (item = { pending: 0, by: caller() }));
    item.pending++;
    if (!timer) timer = later(flush, 700);
  };
  const method = (owner, name, api) => {
    try {
      const d = owner && Object.getOwnPropertyDescriptor(owner, name);
      if (!d || typeof d.value !== "function" || !d.configurable) return;
      d.value = new Proxy(d.value, {
        apply(target, self, args) {
          const label = typeof api === "function" ? api(args) : api;
          if (label) hit(label);
          return Reflect.apply(target, self, args);
        }
      });
      Object.defineProperty(owner, name, d);
    } catch (_) { /* recurso ausente neste motor */ }
  };
  const getter = (owner, name, api) => {
    try {
      const d = owner && Object.getOwnPropertyDescriptor(owner, name);
      if (!d || !d.get || !d.configurable) return;
      d.get = new Proxy(d.get, { apply(target, self, args) { hit(api); return Reflect.apply(target, self, args); } });
      Object.defineProperty(owner, name, d);
    } catch (_) { /* idem */ }
  };
  const ctor = (name, api) => {
    try {
      const d = Object.getOwnPropertyDescriptor(window, name);
      if (!d || typeof d.value !== "function" || !d.configurable) return;
      d.value = new Proxy(d.value, {
        construct(target, args, newTarget) { hit(api); return Reflect.construct(target, args, newTarget); }
      });
      Object.defineProperty(window, name, d);
    } catch (_) { /* idem */ }
  };
  const proto = (name) => (window[name] ? window[name].prototype : null);

  method(proto("HTMLCanvasElement"), "toDataURL", "canvas");
  method(proto("HTMLCanvasElement"), "toBlob", "canvas");
  method(proto("CanvasRenderingContext2D"), "getImageData", "canvas");
  const gl = (args) => (args[0] === 37445 || args[0] === 37446 ? "webgl" : "");
  method(proto("WebGLRenderingContext"), "getParameter", gl);
  method(proto("WebGL2RenderingContext"), "getParameter", gl);
  method(proto("OfflineAudioContext"), "startRendering", "audio");
  ctor("RTCPeerConnection", "webrtc");
  getter(proto("Navigator"), "plugins", "plugins");
  getter(proto("Navigator"), "hardwareConcurrency", "hardware");
  getter(proto("Navigator"), "deviceMemory", "hardware");
  method(proto("Navigator"), "getBattery", "battery");
  method(proto("Navigator"), "sendBeacon", "beacon");
  method(proto("Geolocation"), "getCurrentPosition", "geolocation");
  method(proto("Geolocation"), "watchPosition", "geolocation");
  method(proto("MediaDevices"), "enumerateDevices", "devices");
  method(proto("MediaDevices"), "getUserMedia", "camera");
  method(proto("MediaDevices"), "getDisplayMedia", "screen");
  method(proto("Clipboard"), "readText", "clipboard");
  method(proto("Clipboard"), "read", "clipboard");
  method(window.Notification, "requestPermission", "notification");
  method(proto("ServiceWorkerContainer"), "register", "serviceworker");
  method(proto("PaymentRequest"), "show", "payment");
  method(proto("CredentialsContainer"), "get", "credentials");
  if (window.WebAssembly) {
    for (const name of ["instantiate", "instantiateStreaming", "compile", "compileStreaming"]) {
      method(window.WebAssembly, name, "wasm");
    }
  }
})();
