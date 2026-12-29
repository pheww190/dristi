/**
 * Dristi Interactive Web App Demo (v3.7) — 100% client-side simulation.
 * Demonstrates Chat + tool traces, Lively reactive orb (with optional real mic),
 * Document AI, Notes & Reminders, two-layer permissions, and Voice Clone UX.
 */
(() => {
  const html = document.documentElement;

  // Theme sync with main website
  const logoEls = document.querySelectorAll("[data-logo-dark]");
  const applyTheme = (theme) => {
    html.setAttribute("data-theme", theme);
    localStorage.setItem("dristi-theme", theme);
    const meta = document.querySelector('meta[name="theme-color"]');
    if (meta) meta.setAttribute("content", theme === "light" ? "#f5f5f7" : "#000000");
    logoEls.forEach((el) => (el.src = theme === "light" ? el.dataset.logoLight : el.dataset.logoDark));
  };
  const savedTheme = localStorage.getItem("dristi-theme");
  if (savedTheme === "light" || savedTheme === "dark") applyTheme(savedTheme);
  document.getElementById("themeToggle")?.addEventListener("click", () => {
    applyTheme(html.getAttribute("data-theme") === "dark" ? "light" : "dark");
  });

  // Live clock
  const clockEl = document.getElementById("clockText");
  const updateClock = () => {
    const now = new Date();
    if (clockEl) {
      clockEl.textContent = now.toLocaleTimeString([], { hour: "2-digit", minute: "2-digit", hour12: false });
    }
  };
  updateClock();
  setInterval(updateClock, 15000);

  // Runtime Event Log
  const eventLog = document.getElementById("eventLog");
  function logEvent(msg, level = "") {
    if (!eventLog) return;
    const entry = document.createElement("div");
    entry.className = `log-entry ${level}`;
    const ts = new Date().toLocaleTimeString([], { hour: "2-digit", minute: "2-digit", second: "2-digit", hour12: false });
    entry.innerHTML = `<span class="ts">${ts}</span>${msg}`;
    eventLog.prepend(entry);
    while (eventLog.children.length > 35) eventLog.lastChild.remove();
  }
  document.getElementById("clearLogBtn")?.addEventListener("click", () => {
    if (eventLog) eventLog.innerHTML = "";
  });

  // State
  const state = {
    prism: true,
    mayura: false,
    permissions: [
      { id: "clock.alarms", title: "Alarms & Timers", sub: "Clock · Default ON", on: true, phaseF: false },
      { id: "system.dnd", title: "Do Not Disturb", sub: "System · Default ON", on: true, phaseF: false },
      { id: "call_log.read", title: "Read Call Log", sub: "Contacts · Default ON", on: true, phaseF: false },
      { id: "sms.read", title: "Read SMS", sub: "Contacts · Default ON", on: true, phaseF: false },
      { id: "sms.send", title: "Send SMS", sub: "Contacts · Default OFF (offline allowed)", on: false, phaseF: false },
      { id: "translate.text", title: "Translate Text & Docs", sub: "Services (Phase F) · Default OFF", on: false, phaseF: true },
      { id: "content.dub", title: "Dub Audio / Video", sub: "Services (Phase F) · Default OFF", on: false, phaseF: true },
      { id: "voice_agents.call", title: "Outbound Calls (Call me)", sub: "Services (Phase F) · Default OFF", on: false, phaseF: true },
      { id: "work.research", title: "Cowork Deep Research", sub: "Services (Phase F) · Default OFF", on: false, phaseF: true },
    ],
    notes: [
      {
        title: "Medicine",
        body: "Remind me before afternoon lunch & dinner.",
      },
      {
        title: "Groceries",
        body: "Milk, rice, dal, curry leaves, tomatoes.",
      },
    ],
    selectedDoc: "invoice",
    customDocName: null,
    livelyActive: false,
    visionMode: "camera",
    langIdx: 0,
  };

  const isPermOn = (id) => Boolean(state.permissions.find((p) => p.id === id)?.on);

  // Navigation Tabs
  const tabMeta = {
    chat: ["Dristi Chat", "Prism router · sarvam-105b"],
    lively: ["Lively", "Voice, audio, video & vision"],
    docs: ["Documents", "Sarvam Vision · Extract · Classify · Split"],
    notes: ["Notes", "Room DB · On-device"],
    settings: ["Settings", "Permissions & Phase F Services"],
  };
  const navBtns = document.querySelectorAll(".app-nav button");
  const screens = document.querySelectorAll(".screen");
  const appBarTitle = document.getElementById("appBarTitle");
  const appBarSub = document.getElementById("appBarSub");

  function switchTab(tab) {
    navBtns.forEach((b) => {
      const active = b.dataset.tab === tab;
      b.classList.toggle("active", active);
      b.setAttribute("aria-selected", String(active));
    });
    screens.forEach((s) => s.classList.toggle("is-active", s.id === `screen-${tab}`));
    const meta = tabMeta[tab] || tabMeta.chat;
    if (appBarTitle) appBarTitle.textContent = meta[0];
    if (appBarSub) appBarSub.textContent = tab === "chat"
      ? `${state.prism ? "Prism router ON" : "Full schema"} · sarvam-105b`
      : meta[1];
    logEvent(`Opened <strong>${meta[0]}</strong> screen`);
  }
  navBtns.forEach((b) => b.addEventListener("click", () => switchTab(b.dataset.tab)));
  document.getElementById("openLivelyQuick")?.addEventListener("click", () => switchTab("lively"));

  // Confirmation Sheet helper
  const confirmEl = document.getElementById("phoneConfirm");
  const confirmTitle = document.getElementById("confirmTitle");
  const confirmDesc = document.getElementById("confirmDesc");
  const confirmArgs = document.getElementById("confirmArgs");
  let pendingConfirm = null;

  function askConfirm(title, desc, argsJson) {
    return new Promise((resolve) => {
      pendingConfirm = resolve;
      if (confirmTitle) confirmTitle.textContent = title;
      if (confirmDesc) confirmDesc.textContent = desc;
      if (confirmArgs) confirmArgs.textContent = argsJson;
      if (confirmEl) confirmEl.hidden = false;
    });
  }
  document.getElementById("confirmAllow")?.addEventListener("click", () => {
    if (confirmEl) confirmEl.hidden = true;
    pendingConfirm?.(true);
    pendingConfirm = null;
  });
  document.getElementById("confirmDeny")?.addEventListener("click", () => {
    if (confirmEl) confirmEl.hidden = true;
    pendingConfirm?.(false);
    pendingConfirm = null;
  });

  // 1. CHAT SIMULATOR
  const chatFeed = document.getElementById("chatFeed");
  const chatInput = document.getElementById("chatInput");

  function appendMsg(role, htmlBody, { thought, tool } = {}) {
    if (!chatFeed) return null;
    const wrap = document.createElement("div");
    wrap.className = `msg ${role}`;
    if (thought) {
      const det = document.createElement("details");
      det.className = "thought-box";
      det.innerHTML = `<summary>Thought ▾</summary><p>${thought}</p>`;
      wrap.appendChild(det);
    }
    if (tool) {
      const card = document.createElement("div");
      card.className = "tool-trace";
      card.innerHTML = `
        <div class="tool-trace-head">
          <span><span class="dot ${tool.ok ? "" : "err"}"></span>${tool.name}</span>
          <span>${tool.ms} ms</span>
        </div>
        <pre>${tool.args}\n→ ${tool.result}</pre>
      `;
      wrap.appendChild(card);
    }
    const bubble = document.createElement("div");
    bubble.className = "msg-bubble";
    bubble.innerHTML = htmlBody;
    wrap.appendChild(bubble);
    chatFeed.appendChild(wrap);
    chatFeed.scrollTop = chatFeed.scrollHeight;
    return bubble;
  }

  function streamText(el, fullText, done) {
    let i = 0;
    const timer = setInterval(() => {
      i += 2;
      el.textContent = fullText.slice(0, i);
      if (chatFeed) chatFeed.scrollTop = chatFeed.scrollHeight;
      if (i >= fullText.length) {
        clearInterval(timer);
        done?.();
      }
    }, 18);
  }

  async function handleUserMessage(rawText) {
    const text = rawText.trim();
    if (!text) return;
    appendMsg("user", text.replace(/</g, "&lt;"));
    logEvent(`User prompt → Prism=${state.prism ? "filtered" : "all"}`);
    const q = text.toLowerCase();

    let plan = {
      thought: state.prism
        ? "Prism selected minimal tool schema (0 extra network calls needed)."
        : "Using full tool catalog without Prism routing.",
      reply: "Got it! I can set alarms, toggle DND, read/translate notes, analyze documents, or switch into Lively voice & vision.",
    };

    if (q.includes("alarm") || q.includes("7:00") || q.includes("अलार्म")) {
      const permId = "clock.alarms";
      const ok = isPermOn(permId);
      const args = `{"hour": 7, "minute": 0, "label": "Morning walk"}`;
      plan = {
        thought: "Intent matches Clock alarm. Checking two-layer consent gate for clock.alarms.",
        permId,
        confirmTitle: "Set Android Alarm?",
        confirmDesc: "Dristi wants to create an alarm via the system Clock app.",
        toolName: "set_alarm",
        args,
        ms: 36,
        ok,
        result: ok ? `"Alarm set for 07:00"` : `"PermissionDenied(clock.alarms)"`,
        reply: ok
          ? "Done! Your alarm is set for 07:00 AM — Morning walk."
          : "Blocked by Dristi's consent gate. Enable 'Alarms & Timers' in Settings to run this tool.",
      };
    } else if (q.includes("dnd") || q.includes("do not disturb")) {
      const permId = "system.dnd";
      const ok = isPermOn(permId);
      plan = {
        thought: "Detected system DND command. Verifying system.dnd permission toggle.",
        permId,
        confirmTitle: "Enable Do Not Disturb?",
        confirmDesc: "Turns on Android DND priority mode.",
        toolName: "set_dnd",
        args: `{"enabled": true, "duration_min": 120}`,
        ms: 28,
        ok,
        result: ok ? `"DND enabled (2h)"` : `"PermissionDenied(system.dnd)"`,
        reply: ok
          ? "Do Not Disturb is now ON for the next 2 hours."
          : "Blocked: 'Do Not Disturb' is switched OFF in Settings.",
      };
    } else if (q.includes("मौसम") || q.includes("कल सुबह") || q.includes("हिन्दी")) {
      plan = {
        thought: "Detected hi-IN Devanagari script. Responding natively while keeping reminders context.",
        toolName: "list_reminders",
        args: `{"window": "tomorrow_morning"}`,
        ms: 19,
        ok: true,
        result: `["07:00 Morning walk", "12:30 Medicine"]`,
        reply: "कल सुबह आपके 2 रिमाइंडर हैं: 07:00 बजे मॉर्निंग वॉक और 12:30 बजे दवाई।",
      };
    } else if (q.includes("translate") || q.includes("telugu")) {
      const ok = isPermOn("translate.text");
      plan = {
        thought: "Detected Phase F translation request → checking opt-in permission translate.text.",
        toolName: "translate_text",
        args: `{"target_language_code": "te-IN", "mode": "mayura"}`,
        ms: ok ? 84 : 3,
        ok,
        result: ok ? `"భోజనం తర్వాత నాకు తిరిగి కాల్ చేయండి"` : `"PermissionDenied(translate.text — default OFF)"`,
        reply: ok
          ? "Telugu: భోజనం తర్వాత నాకు తిరిగి కాల్ చేయండి"
          : "Translation is an opt-in Phase F Service (default OFF). Turn on 'Translate Text & Docs' in Settings to allow it.",
      };
    } else if (q.includes("dub")) {
      const ok = isPermOn("content.dub");
      plan = {
        thought: "Detected Content Studio dubbing request → checking opt-in permission content.dub.",
        toolName: "dub_media",
        args: `{"target_language": "ta-IN", "export": "completed"}`,
        ms: ok ? 142 : 2,
        ok,
        result: ok ? `{"job_id": "dub_9f1a", "status": "queued"}` : `"PermissionDenied(content.dub — default OFF)"`,
        reply: ok
          ? "Queued dubbing job dub_9f1a for Tamil (ta-IN). Export status polls data.exports[].status == 'completed'."
          : "Dubbing is disabled by default. Enable 'Dub Audio / Video' under Services in Settings.",
      };
    } else if (q.includes("call me")) {
      const ok = isPermOn("voice_agents.call");
      plan = {
        thought: "Detected outbound Voice Agents request → checking opt-in permission voice_agents.call.",
        toolName: "call_me",
        args: `{"app_config": {"connection_config": {"connection_id": "conn_***"}}}`,
        ms: ok ? 96 : 2,
        ok,
        result: ok ? `"Outbound call scheduled"` : `"PermissionDenied(voice_agents.call — default OFF)"`,
        reply: ok
          ? "Call scheduled via Sarvam Voice Agents using app_config.connection_config."
          : "Outbound calls are opt-in (default OFF). Enable 'Outbound Calls' in Settings first.",
      };
    }

    let toolObj = null;
    if (plan.toolName) {
      if (plan.confirmTitle && plan.ok) {
        const allowed = await askConfirm(plan.confirmTitle, plan.confirmDesc, plan.args);
        if (!allowed) {
          logEvent(`User denied <strong>${plan.toolName}</strong>`, "warn");
          appendMsg("ai", "Action cancelled — nothing changed on your phone.");
          return;
        }
      }
      toolObj = {
        name: plan.toolName,
        ms: plan.ms,
        ok: plan.ok,
        args: plan.args,
        result: plan.result,
      };
      logEvent(
        `${plan.toolName} → <strong>${plan.ok ? "OK" : "DENIED"}</strong> (${plan.ms} ms)`,
        plan.ok ? "ok" : "err"
      );
    }

    const bubble = appendMsg("ai", "", { thought: plan.thought, tool: toolObj });
    if (bubble) streamText(bubble, plan.reply);
  }

  // Initial welcome message
  appendMsg(
    "ai",
    "Hi! I'm Dristi (v3.7 Web Demo). Tap a prompt chip below, speak via Dictate, or switch to <strong>Lively</strong>, <strong>Docs</strong>, or <strong>Settings</strong>.",
    { thought: "Local simulator booted · Phase F Services defaulted OFF · 0 network requests." }
  );

  document.getElementById("chatForm")?.addEventListener("submit", (e) => {
    e.preventDefault();
    const val = chatInput?.value || "";
    if (chatInput) chatInput.value = "";
    handleUserMessage(val);
  });
  document.querySelectorAll("#chatPrompts button").forEach((btn) => {
    btn.addEventListener("click", () => handleUserMessage(btn.dataset.prompt || ""));
  });

  // One-shot Dictate simulation
  const dictateBtn = document.getElementById("dictateBtn");
  dictateBtn?.addEventListener("click", () => {
    dictateBtn.classList.add("is-listening");
    logEvent("One-shot Dictate (saaras:v4) listening…");
    setTimeout(() => {
      dictateBtn.classList.remove("is-listening");
      if (chatInput) chatInput.value = "Set an alarm for 7:00 AM tomorrow";
      logEvent("Dictate transcript ready", "ok");
    }, 1100);
  });

  // 2. LIVELY VOICE ORB (Canvas + optional Web Audio API mic)
  const orbCanvas = document.getElementById("livelyOrbCanvas");
  const ctx = orbCanvas?.getContext("2d");
  const livelyBtn = document.getElementById("livelyToggleBtn");
  const stageStatus = document.getElementById("stageStatusLabel");
  const stageMode = document.getElementById("stageModeLabel");
  const livelyCaptionText = document.getElementById("livelyCaptionText");

  const langs = [
    { name: "हिन्दी", code: "hi-IN", sample: "मैं आपकी स्क्रीन देख रहा हूँ — यहाँ Dristi का वेब डेमो खुला है।" },
    { name: "ಕನ್ನಡ", code: "kn-IN", sample: "ನಾನು ಕೇಳುತ್ತಿದ್ದೇನೆ — ಅಲಾರಂ ಅಥವಾ DND ಸೆಟ್ ಮಾಡಲು ಹೇಳಿ." },
    { name: "తెలుగు", code: "te-IN", sample: "నేను వింటున్నాను — మీకు ఏ సహాయం కావాలి?" },
    { name: "தமிழ்", code: "ta-IN", sample: "நான் கேட்கிறேன் — அலாரம் அல்லது மொழிபெயர்ப்பு செய்யலாம்." },
    { name: "ଓଡ଼ିଆ", code: "od-IN", sample: "ମୁଁ ଶୁଣୁଛି — କୌଣସି କାମ କରିବାକୁ କୁହନ୍ତୁ।" },
    { name: "English", code: "en-IN", sample: "Listening live with barge-in ready. Ask about this view anytime." },
  ];

  let audioCtx = null;
  let analyser = null;
  let micStream = null;
  let freqData = null;
  let orbTime = 0;

  function drawOrb() {
    if (!ctx || !orbCanvas) return;
    const w = orbCanvas.width;
    const h = orbCanvas.height;
    ctx.clearRect(0, 0, w, h);
    orbTime += state.livelyActive ? 0.045 : 0.016;

    let energy = 0.08;
    if (state.livelyActive) {
      if (analyser && freqData) {
        analyser.getByteFrequencyData(freqData);
        const avg = freqData.reduce((a, b) => a + b, 0) / freqData.length;
        energy = Math.max(0.18, avg / 160);
      } else {
        energy = 0.32 + Math.abs(Math.sin(orbTime * 2.1)) * 0.42;
      }
    }

    const isLight = html.getAttribute("data-theme") === "light";
    const stroke = isLight ? "17, 17, 24" : "255, 255, 255";
    const cx = w / 2;
    const cy = h / 2 - 14;
    const baseR = 46 + energy * 18;

    // 3 concentric reactive organic rings
    for (let ring = 0; ring < 3; ring++) {
      ctx.beginPath();
      const rr = baseR + ring * 16;
      const pts = 72;
      for (let i = 0; i <= pts; i++) {
        const a = (i / pts) * Math.PI * 2;
        const wobble =
          Math.sin(a * (3 + ring) + orbTime * (1.6 + ring * 0.4)) * (3 + energy * 11) +
          Math.cos(a * 5 - orbTime * 1.2) * (1.5 + energy * 5);
        const r = rr + wobble;
        const x = cx + Math.cos(a) * r;
        const y = cy + Math.sin(a) * r;
        if (i === 0) ctx.moveTo(x, y);
        else ctx.lineTo(x, y);
      }
      ctx.closePath();
      ctx.strokeStyle = `rgba(${stroke}, ${ring === 0 ? 0.85 : ring === 1 ? 0.4 : 0.18})`;
      ctx.lineWidth = ring === 0 ? 2 : 1.2;
      ctx.stroke();
    }

    // Core glow
    const grad = ctx.createRadialGradient(cx, cy, 4, cx, cy, baseR);
    grad.addColorStop(0, `rgba(${stroke}, ${state.livelyActive ? 0.34 : 0.16})`);
    grad.addColorStop(1, `rgba(${stroke}, 0)`);
    ctx.fillStyle = grad;
    ctx.beginPath();
    ctx.arc(cx, cy, baseR, 0, Math.PI * 2);
    ctx.fill();

    requestAnimationFrame(drawOrb);
  }
  requestAnimationFrame(drawOrb);

  async function toggleLively() {
    state.livelyActive = !state.livelyActive;
    livelyBtn?.classList.toggle("is-active", state.livelyActive);
    if (state.livelyActive) {
      if (stageStatus) stageStatus.textContent = "Listening";
      const cur = langs[state.langIdx];
      if (livelyCaptionText) livelyCaptionText.textContent = cur.sample;
      logEvent(`Lively session started (${cur.code}, mode=${state.visionMode})`, "ok");
      // Try real mic for authentic orb reactivity; fall back smoothly if denied
      if (navigator.mediaDevices?.getUserMedia) {
        try {
          micStream = await navigator.mediaDevices.getUserMedia({ audio: true });
          audioCtx = new (window.AudioContext || window.webkitAudioContext)();
          const src = audioCtx.createMediaStreamSource(micStream);
          analyser = audioCtx.createAnalyser();
          analyser.fftSize = 64;
          freqData = new Uint8Array(analyser.frequencyBinCount);
          src.connect(analyser);
          if (stageStatus) stageStatus.textContent = "Mic Live";
        } catch {
          if (stageStatus) stageStatus.textContent = "Simulated";
        }
      }
    } else {
      if (stageStatus) stageStatus.textContent = "Idle";
      if (livelyCaptionText) livelyCaptionText.textContent = "Voice session ended. Tap Start to resume.";
      micStream?.getTracks().forEach((t) => t.stop());
      micStream = null;
      audioCtx?.close().catch(() => {});
      audioCtx = null;
      analyser = null;
      logEvent("Lively session ended");
    }
  }
  livelyBtn?.addEventListener("click", toggleLively);

  document.getElementById("livelyLangBtn")?.addEventListener("click", () => {
    state.langIdx = (state.langIdx + 1) % langs.length;
    const cur = langs[state.langIdx];
    const lbl = document.getElementById("livelyLangLabel");
    if (lbl) lbl.textContent = cur.name;
    if (livelyCaptionText && state.livelyActive) livelyCaptionText.textContent = cur.sample;
    logEvent(`Lively language locked → <strong>${cur.code}</strong>`);
  });

  document.querySelectorAll(".vision-tabs button").forEach((btn) => {
    btn.addEventListener("click", () => {
      state.visionMode = btn.dataset.vision || "camera";
      document.querySelectorAll(".vision-tabs button").forEach((b) => b.classList.toggle("active", b === btn));
      if (stageMode) {
        stageMode.textContent =
          state.visionMode === "screen" ? "Screen share active"
            : state.visionMode === "photo" ? "Photo loaded"
            : "Camera ready";
      }
      logEvent(`Vision mode → <strong>${state.visionMode}</strong>`);
    });
  });

  document.getElementById("bargeInBtn")?.addEventListener("click", () => {
    if (!state.livelyActive) {
      if (livelyCaptionText) livelyCaptionText.textContent = "Start a session first to simulate barge-in.";
      return;
    }
    if (stageStatus) stageStatus.textContent = "Barge-in!";
    if (livelyCaptionText) livelyCaptionText.textContent = "TTS stopped immediately via AEC — listening to your interruption.";
    logEvent("AEC barge-in triggered — AudioTrack flushed", "warn");
  });

  document.getElementById("livelyVisionBtn")?.addEventListener("click", () => {
    const mode = state.visionMode;
    if (livelyCaptionText) {
      livelyCaptionText.textContent =
        mode === "screen"
          ? "glm5.3-flash: Screen shows Dristi Web Demo with Chat, Lively, Docs, Notes, and Settings tabs."
          : mode === "photo"
          ? "gemma4: Clear document photo detected — tap Docs to Extract or Translate."
          : "gemma4: Back camera view clear and well-lit. Ask anything about what is in frame.";
    }
    logEvent(`Vision frame analyzed (${mode})`, "ok");
  });

  // 3. DOCUMENTS SIMULATOR
  const docResult = document.getElementById("docResult");
  const docPayloads = {
    extract: (name) => ({
      title: `Extract · ${name}`,
      json: `{\n  "vendor": "Apollo Health Clinic",\n  "invoice_no": "INV-2026-4812",\n  "date": "2026-12-21",\n  "total_inr": 1840.00,\n  "gst_included": true\n}`,
    }),
    classify: (name) => ({
      title: `Classify · ${name}`,
      json: `{\n  "document_type": "medical_invoice",\n  "confidence": 0.97,\n  "language": "en-IN"\n}`,
    }),
    split: (name) => ({
      title: `Split · ${name}`,
      json: `[\n  { "part": 1, "pages": "1-2", "label": "Summary & Charges" },\n  { "part": 2, "pages": "3", "label": "GST Receipt" }\n]`,
    }),
    translate: (name) => ({
      title: `Translate (export=${name.endsWith(".md") ? "md" : "txt"})`,
      json: `{\n  "status": "Completed",\n  "target_language_code": "hi-IN",\n  "export_format": "${name.endsWith(".md") ? "md" : "txt"}",\n  "preview": "अपोलो हेल्थ क्लिनिक — कुल राशि ₹1,840.00"\n}`,
    }),
  };

  document.querySelectorAll("#sampleDocs .doc-item").forEach((item) => {
    item.addEventListener("click", () => {
      state.selectedDoc = item.dataset.doc || "invoice";
      state.customDocName = null;
      document.querySelectorAll("#sampleDocs .doc-item").forEach((el) => el.classList.toggle("active", el === item));
      logEvent(`Selected document <strong>${item.querySelector("strong")?.textContent}</strong>`);
    });
  });

  document.getElementById("docFileInput")?.addEventListener("change", (e) => {
    const file = e.target.files?.[0];
    if (!file || !docResult) return;
    state.customDocName = file.name;
    docResult.innerHTML = `<span class="doc-result-label">Loaded locally: <strong>${file.name}</strong> (${Math.max(1, Math.round(file.size / 1024))} KB). Pick an action above.</span>`;
    logEvent(`Picked local file <strong>${file.name}</strong> (never uploaded)`);
  });

  document.querySelectorAll("#docActions button").forEach((btn) => {
    btn.addEventListener("click", () => {
      const action = btn.dataset.action;
      if (action === "translate" && !isPermOn("translate.text")) {
        if (docResult) docResult.innerHTML = `<span style="color:var(--err)">Permission denied: <strong>Translate Text &amp; Docs</strong> (Phase F) defaults OFF. Enable it in Settings.</span>`;
        logEvent("Document translate blocked (translate.text OFF)", "err");
        return;
      }
      const name = state.customDocName || document.querySelector("#sampleDocs .doc-item.active strong")?.textContent || "document.pdf";
      if (docResult) docResult.innerHTML = `<span class="doc-result-label">Running /doc-ai/v1/${action} on ${name}…</span>`;
      setTimeout(() => {
        const res = docPayloads[action](name);
        if (docResult) {
          docResult.innerHTML = `<strong>${res.title}</strong><pre>${res.json}</pre><button type="button" class="ask-chat-btn">Ask in Chat →</button>`;
          docResult.querySelector(".ask-chat-btn")?.addEventListener("click", () => {
            switchTab("chat");
            handleUserMessage(`Summarize ${name}`);
          });
        }
        logEvent(`Document AI <strong>${action}</strong> completed on ${name}`, "ok");
      }, 650);
    });
  });

  // 4. NOTES SIMULATOR
  const notesList = document.getElementById("notesList");
  function renderNotes() {
    if (!notesList) return;
    notesList.innerHTML = state.notes
      .map(
        (n, idx) => `
      <div class="note-card">
        <div class="note-card-head">
          <strong>${n.title}</strong>
          <span class="doc-badge">Room</span>
        </div>
        <p>${n.body}</p>
        <div class="note-card-btns">
          <button type="button" data-tr="${idx}">Translate HI</button>
          <button type="button" data-del="${idx}">Delete</button>
        </div>
      </div>`
      )
      .join("");
    notesList.querySelectorAll("[data-del]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const i = Number(btn.dataset.del);
        const removed = state.notes.splice(i, 1)[0];
        renderNotes();
        logEvent(`Deleted note "${removed?.title}"`);
      });
    });
    notesList.querySelectorAll("[data-tr]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const i = Number(btn.dataset.tr);
        if (!isPermOn("translate.text")) {
          logEvent("Note translate blocked (translate.text OFF)", "err");
          btn.textContent = "Enable in Settings";
          return;
        }
        state.notes[i].body = `${state.notes[i].body}\n[hi-IN]: ${i === 0 ? "दोपहर और रात के भोजन से पहले याद दिलाएँ।" : "दूध, चावल, दाल, करी पत्ता, टमाटर।"}`;
        renderNotes();
        logEvent(`Translated note "${state.notes[i].title}" to hi-IN`, "ok");
      });
    });
  }
  renderNotes();

  document.getElementById("noteForm")?.addEventListener("submit", (e) => {
    e.preventDefault();
    const t = document.getElementById("noteTitle");
    const b = document.getElementById("noteBody");
    if (!t?.value.trim() || !b?.value.trim()) return;
    state.notes.unshift({ title: t.value.trim(), body: b.value.trim() });
    logEvent(`Saved note "${t.value.trim()}"`, "ok");
    t.value = "";
    b.value = "";
    renderNotes();
  });

  // 5. SETTINGS, PERMISSIONS & VOICE CLONE UX
  const permList = document.getElementById("permList");
  function renderPerms() {
    if (!permList) return;
    permList.innerHTML = state.permissions
      .map(
        (p) => `
      <div class="set-row">
        <div>
          <strong>${p.title}</strong>
          <span>${p.sub}</span>
        </div>
        <button type="button" class="toggle ${p.on ? "is-on" : ""}" data-perm="${p.id}" aria-pressed="${p.on}"></button>
      </div>`
      )
      .join("");
    permList.querySelectorAll("[data-perm]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const p = state.permissions.find((x) => x.id === btn.dataset.perm);
        if (!p) return;
        p.on = !p.on;
        btn.classList.toggle("is-on", p.on);
        btn.setAttribute("aria-pressed", String(p.on));
        logEvent(`Permission <strong>${p.id}</strong> → ${p.on ? "ON" : "OFF"}`, p.on ? "ok" : "warn");
      });
    });
  }
  renderPerms();

  document.querySelectorAll("[data-setting]").forEach((btn) => {
    btn.addEventListener("click", () => {
      const k = btn.dataset.setting;
      state[k] = !state[k];
      btn.classList.toggle("is-on", state[k]);
      btn.setAttribute("aria-pressed", String(state[k]));
      logEvent(`Setting <strong>${k}</strong> → ${state[k] ? "ON" : "OFF"}`);
    });
  });

  // Voice Clone recorder UX (matches v3.7: 5s min, 15s auto-stop, level bar, clean error)
  const cloneBtn = document.getElementById("cloneBtn");
  const cloneMeter = document.getElementById("cloneMeter");
  const cloneTimerText = document.getElementById("cloneTimerText");
  const cloneBarFill = document.getElementById("cloneBarFill");
  const cloneStatus = document.getElementById("cloneStatus");
  let cloneTimer = null;
  let cloneSec = 0;

  function stopClone() {
    clearInterval(cloneTimer);
    cloneTimer = null;
    if (cloneMeter) cloneMeter.hidden = true;
    if (cloneBtn) cloneBtn.textContent = "Record sample";
    if (cloneSec < 5) {
      if (cloneStatus) {
        cloneStatus.className = "clone-status is-err";
        cloneStatus.textContent = `Sample too short (${cloneSec}s). Record at least 5 seconds of clear speech.`;
      }
      logEvent(`Voice clone validation failed: ${cloneSec}s < 5s minimum`, "err");
    } else {
      if (cloneStatus) {
        cloneStatus.className = "clone-status is-ok";
        cloneStatus.textContent = `Cloned sample accepted (${cloneSec}s) · Multipart WAV 22050 Hz ready.`;
      }
      logEvent(`Voice clone succeeded (${cloneSec}s sample)`, "ok");
    }
  }

  cloneBtn?.addEventListener("click", () => {
    if (cloneTimer) {
      stopClone();
      return;
    }
    cloneSec = 0;
    if (cloneMeter) cloneMeter.hidden = false;
    if (cloneBtn) cloneBtn.textContent = "Stop & clone";
    if (cloneStatus) {
      cloneStatus.className = "clone-status";
      cloneStatus.textContent = "Recording… speak clearly for 10–15 seconds.";
    }
    logEvent("Voice Clone recorder started (16 kHz PCM16)");
    cloneTimer = setInterval(() => {
      cloneSec += 1;
      const pct = Math.min(100, 28 + Math.random() * 68);
      if (cloneTimerText) cloneTimerText.textContent = `Recording 00:${String(cloneSec).padStart(2, "0")} / 00:15 (min 5s)`;
      if (cloneBarFill) cloneBarFill.style.width = `${pct.toFixed(0)}%`;
      if (cloneSec >= 15) stopClone();
    }, 1000);
  });

  // Guided Tour Chips (Right Panel)
  document.querySelectorAll("[data-tour]").forEach((btn) => {
    btn.addEventListener("click", () => {
      const t = btn.dataset.tour;
      if (t === "alarm") {
        switchTab("chat");
        handleUserMessage("Set an alarm for 7:00 AM tomorrow");
      } else if (t === "lively") {
        switchTab("lively");
        if (!state.livelyActive) toggleLively();
      } else if (t === "doc") {
        switchTab("docs");
        document.querySelector('#docActions button[data-action="extract"]')?.click();
      } else if (t === "perm") {
        switchTab("settings");
      } else if (t === "clone") {
        switchTab("settings");
        cloneBtn?.scrollIntoView({ behavior: "smooth", block: "center" });
      }
    });
  });

  // Honor URL hash (e.g. demo.html#lively)
  const hashTab = window.location.hash.replace("#", "");
  if (tabMeta[hashTab]) switchTab(hashTab);
  logEvent("Dristi v3.7 web simulator ready", "ok");
})();
