/* Ponte do painel com o Gecko. No Windows há outro bridge.js com a mesma interface. */
"use strict";
window.SMBridge = {
  platform: "android",
  async call(type, args) {
    const answer = await browser.runtime.sendMessage({ ...(args || {}), type });
    if (!answer) throw new Error("O coletor não respondeu");
    if (answer.error) throw new Error(answer.error);
    return answer.value;
  }
};
