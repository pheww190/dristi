(() => {
  const html = document.documentElement;

  // All 13 cropped app screenshots (zero status bar / gesture pill)
  const ALL_SCREENSHOTS = [
    {
      src: "screenshots/lively-kannada-listening.jpg",
      title: "Lively · Listening (Kannada)",
      sub: "Speaks Kannada — the transcript follows",
      tag: "Live Voice",
      cat: "voice",
    },
    {
      src: "screenshots/chat-alarm-tool-te.jpg",
      title: "Set an alarm by voice",
      sub: "Telugu voice command sets an alarm in the Clock app",
      tag: "Tool Call",
      cat: "tools",
    },
    {
      src: "screenshots/chat-alarm-tool-en.jpg",
      title: "See every step",
      sub: "Open a step to see what it did and what came back",
      tag: "Tool Call",
      cat: "tools",
    },
    {
      src: "screenshots/permissions.png",
      title: "Permissions",
      sub: "Android permissions and Dristi's own switches, side by side",
      tag: "Permissions",
      cat: "permissions",
    },
    {
      src: "screenshots/lively-telugu-capabilities.jpg",
      title: "Lively · Telugu",
      sub: "Explains what it can do, in Telugu",
      tag: "Live Voice",
      cat: "voice",
    },
    {
      src: "screenshots/chat-thought.png",
      title: "Thinking + answer",
      sub: "The thinking behind a reply, if you want to read it",
      tag: "Reasoning",
      cat: "chat",
    },
    {
      src: "screenshots/lively-alarm-toast.jpg",
      title: "Alarm set by voice",
      sub: "A spoken request sets the alarm",
      tag: "Tool Call",
      cat: "tools",
    },
    {
      src: "screenshots/lively-kannada-intro.jpg",
      title: "Lively · Kannada",
      sub: "Speaks back in Kannada with live captions",
      tag: "Live Voice",
      cat: "voice",
    },
    {
      src: "screenshots/lively-kannada-capabilities.jpg",
      title: "Ask about your phone",
      sub: "It explains what it can do on your device",
      tag: "Live Voice",
      cat: "voice",
    },
    {
      src: "screenshots/lively-telugu-listening.jpg",
      title: "Lively · Listening (Telugu)",
      sub: "The mic stays open for follow-up questions",
      tag: "Live Voice",
      cat: "voice",
    },
    {
      src: "screenshots/lively-telugu-speaking.jpg",
      title: "Lively · Telugu",
      sub: "Answers in Telugu",
      tag: "Live Voice",
      cat: "voice",
    },
    {
      src: "screenshots/chat-tools.png",
      title: "Chat",
      sub: "Ask what it can do on your phone",
      tag: "Chat",
      cat: "chat",
    },
    {
      src: "screenshots/chat-tool-list.png",
      title: "Tools on your device",
      sub: "Every tool it can use, and whether it is on",
      tag: "Tool Call",
      cat: "tools",
    },
  ];

  // 1. Theme toggle + logo swap
  const themeToggle = document.getElementById("themeToggle");
  const logoEls = document.querySelectorAll("[data-logo-dark]");
  function applyTheme(theme) {
    html.setAttribute("data-theme", theme);
    localStorage.setItem("dristi-theme", theme);
    const metaTheme = document.querySelector('meta[name="theme-color"]');
    if (metaTheme) metaTheme.setAttribute("content", theme === "light" ? "#f6f6f7" : "#000000");
    logoEls.forEach((img) => {
      img.src = theme === "light" ? img.dataset.logoLight : img.dataset.logoDark;
    });
  }
  const savedTheme = localStorage.getItem("dristi-theme");
  if (savedTheme === "light" || savedTheme === "dark") applyTheme(savedTheme);
  themeToggle?.addEventListener("click", () => {
    applyTheme(html.getAttribute("data-theme") === "dark" ? "light" : "dark");
  });

  // 2. Mobile nav menu
  const menuToggle = document.getElementById("menuToggle");
  const navLinks = document.getElementById("navLinks");
  menuToggle?.addEventListener("click", () => {
    const open = navLinks.classList.toggle("is-open");
    menuToggle.setAttribute("aria-expanded", String(open));
  });
  navLinks?.querySelectorAll("a").forEach((link) => {
    link.addEventListener("click", () => {
      navLinks.classList.remove("is-open");
      menuToggle?.setAttribute("aria-expanded", "false");
    });
  });

  // 3. Scroll progress
  const scrollProgress = document.getElementById("scrollProgress");
  const updateProgress = () => {
    const max = document.documentElement.scrollHeight - window.innerHeight;
    if (scrollProgress) {
      scrollProgress.style.width = `${max > 0 ? Math.min(100, (window.scrollY / max) * 100) : 0}%`;
    }
  };
  window.addEventListener("scroll", updateProgress, { passive: true });
  updateProgress();

  // 4. Scroll reveal
  const revealEls = document.querySelectorAll(".reveal");
  if ("IntersectionObserver" in window) {
    const io = new IntersectionObserver(
      (entries) => {
        entries.forEach((entry) => {
          if (!entry.isIntersecting) return;
          const delay = Number(entry.target.getAttribute("data-delay") || 0);
          setTimeout(() => entry.target.classList.add("is-visible"), delay);
          io.unobserve(entry.target);
        });
      },
      { threshold: 0.06, rootMargin: "0px 0px -20px 0px" }
    );
    revealEls.forEach((el) => io.observe(el));
  } else {
    revealEls.forEach((el) => el.classList.add("is-visible"));
  }

  // 5. Spotlight glow (desktop pointer)
  document.querySelectorAll(".spotlight").forEach((card) => {
    card.addEventListener("pointermove", (e) => {
      if (e.pointerType !== "mouse") return;
      const r = card.getBoundingClientRect();
      card.style.setProperty("--mx", `${e.clientX - r.left}px`);
      card.style.setProperty("--my", `${e.clientY - r.top}px`);
    });
  });

  // 6. React Bits Card Swap 3D Deck (Hero)
  const swapCards = Array.from(document.querySelectorAll("#cardSwap .swap-card"));
  const deckStatus = document.getElementById("deckStatus");
  let deckOffset = 0;
  let deckTimer = null;

  function renderDeck() {
    const n = swapCards.length;
    if (!n) return;
    swapCards.forEach((card, i) => {
      const slot = (i - deckOffset + n) % n;
      card.setAttribute("data-slot", String(slot));
    });
    if (deckStatus) deckStatus.textContent = `${deckOffset + 1} / ${n}`;
  }

  function advanceDeck(delta = 1) {
    if (!swapCards.length) return;
    deckOffset = (deckOffset + delta + swapCards.length) % swapCards.length;
    renderDeck();
  }

  function startDeckAuto() {
    stopDeckAuto();
    deckTimer = setInterval(() => advanceDeck(1), 4200);
  }
  function stopDeckAuto() {
    if (deckTimer) {
      clearInterval(deckTimer);
      deckTimer = null;
    }
  }

  document.getElementById("deckNext")?.addEventListener("click", () => { advanceDeck(1); startDeckAuto(); });
  document.getElementById("deckPrev")?.addEventListener("click", () => { advanceDeck(-1); startDeckAuto(); });

  const cardSwapEl = document.getElementById("cardSwap");
  let dragStartX = null;
  cardSwapEl?.addEventListener("pointerdown", (e) => { dragStartX = e.clientX; });
  cardSwapEl?.addEventListener("pointerup", (e) => {
    if (dragStartX === null) return;
    const dx = e.clientX - dragStartX;
    dragStartX = null;
    if (Math.abs(dx) > 36) {
      advanceDeck(dx < 0 ? 1 : -1);
      startDeckAuto();
    }
  });
  swapCards.forEach((card) => {
    card.addEventListener("click", () => {
      if (card.getAttribute("data-slot") === "0") {
        openLightbox(Number(card.dataset.lbIndex || 0));
      } else {
        advanceDeck(1);
        startDeckAuto();
      }
    });
  });
  cardSwapEl?.addEventListener("mouseenter", stopDeckAuto);
  cardSwapEl?.addEventListener("mouseleave", startDeckAuto);
  renderDeck();
  startDeckAuto();

  // 7. Infinite Marquee Strip (duplicated for seamless loop)
  const marqueeRowA = document.getElementById("marqueeRowA");
  if (marqueeRowA) {
    const items = [...ALL_SCREENSHOTS, ...ALL_SCREENSHOTS];
    marqueeRowA.innerHTML = items
      .map(
        (s, i) =>
          `<button type="button" class="marquee-item" data-lb-index="${i % ALL_SCREENSHOTS.length}" aria-label="${s.title}">` +
          `<img src="${s.src}" alt="${s.title}" loading="lazy" />` +
          `</button>`
      )
      .join("");
    marqueeRowA.querySelectorAll(".marquee-item").forEach((el) => {
      el.addEventListener("click", () => openLightbox(Number(el.dataset.lbIndex)));
    });
  }

  // 8. Aceternity Focus Cards + 3D Card Effect + Specular Glare (all 13 screenshots)
  const focusGrid = document.getElementById("focusGrid");
  const filterBtns = document.querySelectorAll(".filter-chip");
  let activeFilter = "all";

  function renderGallery() {
    if (!focusGrid) return;
    const list = ALL_SCREENSHOTS.map((item, idx) => ({ ...item, idx })).filter(
      (item) => activeFilter === "all" || item.cat === activeFilter
    );

    focusGrid.innerHTML = list
      .map(
        (item) => `
        <figure class="focus-card" tabindex="0" role="button" data-lb-index="${item.idx}" aria-label="Open ${item.title}">
          <div class="focus-media">
            <img src="${item.src}" alt="${item.title}" loading="lazy" />
            <span class="focus-tag">${item.tag}</span>
          </div>
          <figcaption>
            <strong>${item.title}</strong>
            <span>${item.sub}</span>
          </figcaption>
        </figure>`
      )
      .join("");

    const cards = focusGrid.querySelectorAll(".focus-card");
    cards.forEach((card) => {
      const idx = Number(card.dataset.lbIndex);
      card.addEventListener("click", () => openLightbox(idx));
      card.addEventListener("keydown", (e) => {
        if (e.key === "Enter" || e.key === " ") {
          e.preventDefault();
          openLightbox(idx);
        }
      });
      card.addEventListener("pointerenter", (e) => {
        if (e.pointerType !== "mouse") return;
        focusGrid.classList.add("has-hover");
        card.classList.add("is-hovered");
      });
      card.addEventListener("pointermove", (e) => {
        if (e.pointerType !== "mouse") return;
        const rect = card.getBoundingClientRect();
        const px = (e.clientX - rect.left) / rect.width;
        const py = (e.clientY - rect.top) / rect.height;
        card.style.setProperty("--rx", `${((0.5 - py) * 11).toFixed(2)}deg`);
        card.style.setProperty("--ry", `${((px - 0.5) * 13).toFixed(2)}deg`);
        card.style.setProperty("--gx", `${(px * 100).toFixed(1)}%`);
        card.style.setProperty("--gy", `${(py * 100).toFixed(1)}%`);
      });
      card.addEventListener("pointerleave", () => {
        card.classList.remove("is-hovered");
        card.style.setProperty("--rx", "0deg");
        card.style.setProperty("--ry", "0deg");
        focusGrid.classList.remove("has-hover");
      });
    });
  }

  filterBtns.forEach((btn) => {
    btn.addEventListener("click", () => {
      activeFilter = btn.dataset.filter || "all";
      filterBtns.forEach((b) => b.classList.toggle("active", b === btn));
      renderGallery();
    });
  });
  renderGallery();

  // 8. Interactive Indian Language Dual-Script Preview
  const langDemos = [
    { tag: "hi-IN · Auto-detected", user: "“कल सुबह सात बजे का अलार्म लगा दो”", tool: "set_alarm({ hour: 7, minute: 0 }) → Allowed", native: "जी, मैंने कल सुबह 7:00 बजे का अलार्म लगा दिया है।", en: "Ji, maine kal subah 7:00 baje ka alarm laga diya hai." },
    { tag: "kn-IN · Auto-detected", user: "“ನೀನು ಏನೇನು ಮಾಡಬಹುದು?”", tool: "voice_reply · saaras:v4 → bulbul:v4-flash", native: "ನಾನು ನಿಮ್ಮ ಫೋನ್‌ನಲ್ಲಿ ಅಲಾರಂ, ಟೈಮರ್ ಮತ್ತು DND ಸೆಟ್ ಮಾಡಬಲ್ಲೆ.", en: "Naanu nimma phone-nalli alarm, timer mattu DND set maadaballe." },
    { tag: "te-IN · Auto-detected", user: "“ఏదో ఒకటి చేసి చూపించు.”", tool: "set_alarm({ hour: 12, minute: 30, label: 'టీ టెస్ట్' }) → 76 ms", native: "చూడండి, నేను మధ్యాహ్నం 12:30 కి అలారం సెట్ చేశాను.", en: "Choodandi, nenu madhyahnam 12:30 ki alarm set chesanu." },
    { tag: "ta-IN · Auto-detected", user: "“இப்போது Do Not Disturb ஆன் செய்”", tool: "set_dnd({ enabled: true }) → Allowed", native: "சரி, Do Not Disturb ஆன் செய்துவிட்டேன்.", en: "Sari, Do Not Disturb on seithuvitten." },
    { tag: "bn-IN · Auto-detected", user: "“প্রতিদিন রাত দশটায় রিমাইন্ডার দাও”", tool: "schedule_task(DAILY, 22:00) → Saved", native: "ঠিক আছে, প্রতিদিন রাত ১০টায় রিমাইন্ডার সেট করেছি।", en: "Thik ache, protidin raat 10tay reminder set korechi." },
    { tag: "en-IN · Auto-detected", user: "“Try setting an alarm for the next ten minutes.”", tool: "set_alarm({ hour: 14, minute: 30 }) → 36 ms", native: "Done! I've set an alarm for 14:30. Anything else?", en: "Done! I've set an alarm for 14:30. Anything else?" },
    { tag: "mr-IN · Auto-detected", user: "“आवाज कमी करा आणि मीटिंगची आठवण द्या”", tool: "set_volume(30%) · schedule_task(ONCE) → OK", native: "मी आवाज कमी केला आहे आणि मीटिंगचा रिमाइंडर लावला आहे.", en: "Mi awaj kami kela ahe ani meetingcha reminder lavla ahe." },
    { tag: "gu-IN · Auto-detected", user: "“આજની મીટિંગની નોટિફિકેશન મોકલો”", tool: "send_notification('Meeting reminder') → OK", native: "મેં આજની મીટિંગ માટે નોટિફિકેશન મોકલી દીધું છે.", en: "Me aajni meeting mate notification mokli didhu che." },
    { tag: "ml-IN · Auto-detected", user: "“വൈഫൈ സെറ്റിംഗ്സ് തുറക്കൂ”", tool: "open_settings({ page: 'wifi' }) → OK", native: "തീർച്ചയായും, വൈഫൈ സെറ്റിംഗ്സ് തുറക്കുന്നു.", en: "Theerchayayum, Wi-Fi settings thurakkunnu." },
    { tag: "pa-IN · Auto-detected", user: "“ਸਵੇਰੇ ਛੇ ਵਜੇ ਦਾ ਅਲਾਰਮ ਲਗਾਓ”", tool: "set_alarm({ hour: 6, minute: 0 }) → OK", native: "ਠੀਕ ਹੈ, ਸਵੇਰੇ 6 ਵਜੇ ਦਾ ਅਲਾਰਮ ਲਗਾ ਦਿੱਤਾ ਹੈ।", en: "Theek hai, savere 6 vaje da alarm laga ditta hai." },
    { tag: "or/od-IN · Auto-detected", user: "“ମୋର ଶେଷ କଲ୍ ଲଗ୍ ଦେଖାଅ”", tool: "read_call_log({ limit: 3 }) → OK", native: "ଆପଣଙ୍କର ଶେଷ ତିନୋଟି କଲ୍ ବିବରଣୀ ଏଠାରେ ଅଛି।", en: "Apanankara sesha tinoti call bibarani ethare achhi." },
  ];

  let lpIndex = 0;
  let lpEnglish = false;
  const lpCard = document.getElementById("langPreviewCard");
  const lpTag = document.getElementById("lpTag");
  const lpUser = document.getElementById("lpUser");
  const lpTool = document.getElementById("lpTool");
  const lpReply = document.getElementById("lpReply");
  const lpModeToggle = document.getElementById("lpModeToggle");
  const langPills = document.querySelectorAll(".lang-pill");

  function renderLangPreview() {
    const item = langDemos[lpIndex];
    langPills.forEach((p, i) => p.classList.toggle("active", i === lpIndex));
    lpCard?.classList.add("is-switching");
    setTimeout(() => {
      if (lpTag) lpTag.textContent = item.tag;
      if (lpUser) lpUser.textContent = item.user;
      if (lpTool) lpTool.textContent = item.tool;
      if (lpReply) lpReply.textContent = lpEnglish ? item.en : item.native;
      if (lpModeToggle) {
        lpModeToggle.textContent = lpEnglish ? "EN text" : "Native";
        lpModeToggle.classList.toggle("is-english", lpEnglish);
      }
      lpCard?.classList.remove("is-switching");
    }, 110);
  }

  langPills.forEach((pill) => {
    pill.addEventListener("click", () => {
      lpIndex = Number(pill.dataset.demo || 0);
      renderLangPreview();
    });
  });
  lpModeToggle?.addEventListener("click", () => {
    lpEnglish = !lpEnglish;
    renderLangPreview();
  });

  // 9. Interactive How It Works stepper
  const flowData = [
    { tag: "Step 01 · Input Layer", title: "Speak naturally — continuous or one-shot", desc: "Tap the mic for continuous live voice sessions captured via native AudioRecord (16 kHz mono PCM16, 20 ms chunks) with optional Acoustic Echo Cancellation, use one-shot dictation in the composer, or type in any script.", code: "AudioRecord (VOICE_RECOGNITION / AEC) → 640 B PCM16 chunks @ 20 ms" },
    { tag: "Step 02 · Speech Recognition", title: "Auto-detect & transcribe in all Indian languages", desc: "Audio streams over OkHttp WebSocket straight to Sarvam's Saaras v4 realtime endpoint with VAD endpointing enabled. Partial transcripts appear live, and final utterances commit directly into Room history.", code: "wss://api.sarvam.ai/speech-to-text-realtime/ws?model=saaras:v4&mode=transcribe&language_code=auto" },
    { tag: "Step 03 · Reasoning & Planning", title: "Full conversation context via Sarvam 105B", desc: "Chat completions run directly against Sarvam's v2 endpoint using your Keystore-encrypted API key. Reasoning blocks (<think>) are separated cleanly from spoken answers and displayed in an expandable trace.", code: "POST https://api.sarvam.ai/v2/chat/completions · sarvam-105b / sarvam-105b-conversations" },
    { tag: "Step 04 · Two-Layer Consent Gate", title: "Safe Android actions & offline routines", desc: "Before any device tool runs, ToolRegistry verifies both the Android OS runtime/special permission and Dristi's own tool toggle — backed by ConfirmationCoordinator for origin-aware safety.", code: "ToolRegistry.execute(name, args) → OS Check ∧ Tool Switch ∧ Confirmation" },
    { tag: "Step 05 · Voice Synthesis & Sync", title: "Speak back, schedule reminders & persist locally", desc: "Responses play through Bulbul v4 Flash or v3 WebSocket as raw PCM16 frames via AudioTrack, recurring tasks register in WorkManager, and Room persists history, traces, documents, and cached voice previews.", code: "wss://api.sarvam.ai/text-to-speech/ws?model=bulbul:v4-flash → AudioTrack + WorkManager + Room" },
  ];

  const stepBtns = document.querySelectorAll(".flow-step");
  const flowPanel = document.getElementById("flowPanel");
  const flowTag = document.getElementById("flowTag");
  const flowTitle = document.getElementById("flowTitle");
  const flowDesc = document.getElementById("flowDesc");
  const flowCode = document.getElementById("flowCode");
  const flowDots = document.querySelectorAll("#flowDots span");
  let activeStep = 0;
  let flowTimer = null;

  function setStep(idx) {
    activeStep = idx;
    const item = flowData[idx];
    stepBtns.forEach((btn, i) => {
      btn.classList.toggle("active", i === idx);
      btn.setAttribute("aria-selected", String(i === idx));
    });
    flowDots.forEach((dot, i) => dot.classList.toggle("active", i === idx));
    flowPanel?.classList.add("is-switching");
    setTimeout(() => {
      if (flowTag) flowTag.textContent = item.tag;
      if (flowTitle) flowTitle.textContent = item.title;
      if (flowDesc) flowDesc.textContent = item.desc;
      if (flowCode) flowCode.textContent = item.code;
      flowPanel?.classList.remove("is-switching");
    }, 100);
  }
  function startFlow() {
    stopFlow();
    flowTimer = setInterval(() => setStep((activeStep + 1) % flowData.length), 5600);
  }
  function stopFlow() {
    if (flowTimer) {
      clearInterval(flowTimer);
      flowTimer = null;
    }
  }
  stepBtns.forEach((btn) => btn.addEventListener("click", () => { setStep(Number(btn.dataset.step)); startFlow(); }));
  document.querySelector(".flow-layout")?.addEventListener("mouseenter", stopFlow);
  document.querySelector(".flow-layout")?.addEventListener("mouseleave", startFlow);
  startFlow();

  // 10. Lightbox Modal (all 13 screenshots, arrows + Esc)
  const lightbox = document.getElementById("lightbox");
  const lightboxImg = document.getElementById("lightboxImg");
  const lightboxTitle = document.getElementById("lightboxTitle");
  const lightboxSub = document.getElementById("lightboxSub");
  const lightboxCount = document.getElementById("lightboxCount");
  let lbIndex = 0;

  function openLightbox(index) {
    lbIndex = (index + ALL_SCREENSHOTS.length) % ALL_SCREENSHOTS.length;
    const s = ALL_SCREENSHOTS[lbIndex];
    if (lightboxImg) {
      lightboxImg.src = s.src;
      lightboxImg.alt = s.title;
    }
    if (lightboxTitle) lightboxTitle.textContent = s.title;
    if (lightboxSub) lightboxSub.textContent = s.sub;
    if (lightboxCount) lightboxCount.textContent = `${lbIndex + 1} / ${ALL_SCREENSHOTS.length}`;
    if (lightbox) lightbox.hidden = false;
    document.body.style.overflow = "hidden";
  }

  function closeLightbox() {
    if (lightbox) lightbox.hidden = true;
    document.body.style.overflow = "";
  }

  document.getElementById("lightboxClose")?.addEventListener("click", closeLightbox);
  document.getElementById("lightboxPrev")?.addEventListener("click", () => openLightbox(lbIndex - 1));
  document.getElementById("lightboxNext")?.addEventListener("click", () => openLightbox(lbIndex + 1));
  lightbox?.addEventListener("click", (e) => {
    if (e.target === lightbox) closeLightbox();
  });
  window.addEventListener("keydown", (e) => {
    if (lightbox?.hidden) return;
    if (e.key === "Escape") closeLightbox();
    if (e.key === "ArrowLeft") openLightbox(lbIndex - 1);
    if (e.key === "ArrowRight") openLightbox(lbIndex + 1);
  });

  // 11. Remastered Launch Film Controls
  const launchVideo = document.getElementById("launchVideo");
  const filmOverlayPlay = document.getElementById("filmOverlayPlay");
  const filmPlayBtn = document.getElementById("filmPlayBtn");

  function playFilmWithSound() {
    if (!launchVideo) return;
    launchVideo.muted = false;
    launchVideo.play().catch(() => {});
    filmOverlayPlay?.classList.add("is-hidden");
    launchVideo.scrollIntoView({ behavior: "smooth", block: "center" });
  }

  filmOverlayPlay?.addEventListener("click", playFilmWithSound);
  filmPlayBtn?.addEventListener("click", playFilmWithSound);
  launchVideo?.addEventListener("play", () => filmOverlayPlay?.classList.add("is-hidden"));
  launchVideo?.addEventListener("ended", () => filmOverlayPlay?.classList.remove("is-hidden"));

  // 12. Cursor Aura (desktop pointer, smooth RAF lerp)
  const aura = document.getElementById("cursorAura");
  const reducedMotion = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
  if (aura && !reducedMotion && window.matchMedia("(hover: hover) and (pointer: fine)").matches) {
    let ax = window.innerWidth * 0.5;
    let ay = window.innerHeight * 0.35;
    let tx = ax;
    let ty = ay;
    let auraVisible = false;
    window.addEventListener("pointermove", (e) => {
      if (e.pointerType !== "mouse") return;
      tx = e.clientX;
      ty = e.clientY;
      if (!auraVisible) {
        auraVisible = true;
        aura.classList.add("is-active");
      }
    }, { passive: true });
    document.addEventListener("pointerleave", () => {
      auraVisible = false;
      aura.classList.remove("is-active");
    });
    const tickAura = () => {
      ax += (tx - ax) * 0.1;
      ay += (ty - ay) * 0.1;
      aura.style.left = `${ax}px`;
      aura.style.top = `${ay}px`;
      requestAnimationFrame(tickAura);
    };
    requestAnimationFrame(tickAura);
  }

  // 13. Magnetic Buttons (tactile cursor attraction)
  if (!reducedMotion && window.matchMedia("(hover: hover) and (pointer: fine)").matches) {
    document.querySelectorAll(".btn-magnetic").forEach((btn) => {
      btn.addEventListener("pointermove", (e) => {
        if (e.pointerType !== "mouse") return;
        const r = btn.getBoundingClientRect();
        const dx = (e.clientX - (r.left + r.width / 2)) * 0.14;
        const dy = (e.clientY - (r.top + r.height / 2)) * 0.2;
        btn.style.transform = `translate3d(${dx.toFixed(1)}px, ${dy.toFixed(1)}px, 0)`;
      });
      btn.addEventListener("pointerleave", () => {
        btn.style.transform = "";
      });
    });
  }

  // 14. Papercraft 3D Tilt Cards (smooth spring reset)
  if (!reducedMotion && window.matchMedia("(hover: hover) and (pointer: fine)").matches) {
    document.querySelectorAll(".tilt-card").forEach((card) => {
      card.addEventListener("pointermove", (e) => {
        if (e.pointerType !== "mouse") return;
        const r = card.getBoundingClientRect();
        const px = (e.clientX - r.left) / r.width;
        const py = (e.clientY - r.top) / r.height;
        const rx = ((0.5 - py) * 5.2).toFixed(2);
        const ry = ((px - 0.5) * 6.0).toFixed(2);
        card.classList.add("is-tilting");
        card.style.transform = `perspective(1000px) rotateX(${rx}deg) rotateY(${ry}deg) translateY(-3px)`;
      });
      card.addEventListener("pointerleave", () => {
        card.classList.remove("is-tilting");
        card.style.transform = "";
      });
    });
  }

  // 15. Animated Hero Counters
  document.querySelectorAll("[data-count]").forEach((el) => {
    const target = Number(el.dataset.count || 0);
    const suffix = el.dataset.suffix || "";
    if (reducedMotion || target === 0) {
      el.textContent = `${target}${suffix}`;
      return;
    }
    let started = false;
    const obs = new IntersectionObserver((entries) => {
      if (!entries[0]?.isIntersecting || started) return;
      started = true;
      const start = performance.now();
      const dur = 950;
      const step = (now) => {
        const p = Math.min(1, (now - start) / dur);
        const eased = 1 - Math.pow(1 - p, 3);
        el.textContent = `${Math.round(target * eased)}${suffix}`;
        if (p < 1) requestAnimationFrame(step);
      };
      requestAnimationFrame(step);
      obs.disconnect();
    });
    obs.observe(el);
  });

  // 16. Cycling Mini Phone Demo Preview (Landing Page)
  const miniChat = document.getElementById("demoMiniChat");
  const miniLang = document.getElementById("miniScenarioLang");
  const miniOrb = document.getElementById("miniOrbStatus");
  if (miniChat) {
    const scenarios = [
      {
        lang: "hi-IN",
        status: "Prism router · set_alarm · 36 ms",
        user: "कल सुबह 7 बजे का अलार्म लगा दो",
        tool: "set_alarm(07:00) → Allowed",
        ai: "जी, कल सुबह 7:00 बजे का अलार्म सेट हो गया है।",
      },
      {
        lang: "te-IN",
        status: "gemma4 vision · 142 ms",
        user: "ఈ బిల్‌లో మొత్తం ఎంత ఉంది?",
        tool: "doc_extract(total) → ₹1,840",
        ai: "ఈ ఇన్‌వాయిస్‌లో మొత్తం ₹1,840 ఉంది (GST సహా).",
      },
      {
        lang: "en-IN",
        status: "saaras:v4 → bulbul:v4-flash",
        user: "Turn on Do Not Disturb until 9 PM",
        tool: "set_dnd(enabled=true) → OK",
        ai: "Done. Do Not Disturb is active and scheduled to clear at 9:00 PM.",
      },
    ];
    let sIdx = 0;
    const renderScenario = () => {
      const s = scenarios[sIdx];
      if (miniLang) miniLang.textContent = s.lang;
      if (miniOrb) miniOrb.textContent = s.status;
      miniChat.innerHTML = "";
      const b1 = document.createElement("div");
      b1.className = "mini-bubble user";
      b1.textContent = s.user;
      miniChat.appendChild(b1);
      setTimeout(() => {
        const b2 = document.createElement("div");
        b2.className = "mini-bubble tool";
        b2.innerHTML = `<span class="ok-dot"></span><span>${s.tool}</span>`;
        miniChat.appendChild(b2);
      }, 420);
      setTimeout(() => {
        const b3 = document.createElement("div");
        b3.className = "mini-bubble ai";
        b3.textContent = s.ai;
        miniChat.appendChild(b3);
      }, 880);
      sIdx = (sIdx + 1) % scenarios.length;
    };
    renderScenario();
    setInterval(renderScenario, 4600);
  }

  // Latest videos rail — reads videos.json (newest first). X posts use the official X embed.
  const videoRail = document.getElementById("videoRail");
  const videoFollowLinks = document.getElementById("videoFollowLinks");

  const loadTwitterWidgets = (container) => {
    const run = () => {
      if (window.twttr && window.twttr.widgets) {
        window.twttr.widgets.load(container);
      }
    };
    if (window.twttr && window.twttr.widgets) {
      run();
      return;
    }
    let script = document.getElementById("twitter-widgets-js");
    if (!script) {
      script = document.createElement("script");
      script.id = "twitter-widgets-js";
      script.async = true;
      script.src = "https://platform.twitter.com/widgets.js";
      script.charset = "utf-8";
      document.body.appendChild(script);
    }
    script.addEventListener("load", run);
  };

  if (videoRail) {
    fetch("videos.json", { cache: "no-store" })
      .then((r) => (r.ok ? r.json() : null))
      .then((data) => {
        const list = (data && Array.isArray(data.videos) ? data.videos : []).slice();
        list.sort((a, b) => String(b.date || "").localeCompare(String(a.date || "")));
        videoRail.innerHTML = "";

        list.forEach((v) => {
          const card = document.createElement("article");
          card.className = "video-card";

          if (v.type === "x" && v.url) {
            const bq = document.createElement("blockquote");
            bq.className = "twitter-tweet";
            bq.setAttribute("data-theme", "dark");
            bq.setAttribute("data-dnt", "true");
            const link = document.createElement("a");
            link.href = v.url;
            link.textContent = v.author || "View post on X";
            bq.appendChild(link);
            card.appendChild(bq);
          } else if (v.src) {
            const vid = document.createElement("video");
            vid.src = v.src;
            if (v.poster) vid.poster = v.poster;
            vid.controls = true;
            vid.playsInline = true;
            vid.preload = "metadata";
            vid.setAttribute("aria-label", v.title || "Dristi video");
            card.appendChild(vid);
            if (v.title) {
              const cap = document.createElement("p");
              cap.className = "video-caption";
              cap.textContent = v.title;
              card.appendChild(cap);
            }
          }
          videoRail.appendChild(card);
        });

        if (list.some((v) => v.type === "x")) loadTwitterWidgets(videoRail);

        if (videoFollowLinks && data && Array.isArray(data.accounts)) {
          videoFollowLinks.innerHTML = "";
          data.accounts.forEach((acct) => {
            const a = document.createElement("a");
            a.className = "video-follow-link";
            a.href = acct.url;
            a.target = "_blank";
            a.rel = "noopener noreferrer";
            a.textContent = acct.handle;
            videoFollowLinks.appendChild(a);
          });
        }
      })
      .catch(() => {});
  }

  // Hero video deck — one clip at a time; the others peek behind. Sound on by default.
  const videoDeck = document.getElementById("videoDeck");
  if (videoDeck) {
    const deckCards = Array.from(videoDeck.querySelectorAll(".swap-card"));
    const deckVideos = deckCards.map((c) => c.querySelector("video"));
    const deckLabel = document.getElementById("videoDeckStatus");
    const deckPlayBtn = document.getElementById("videoDeckPlay");
    let activeClip = 0;

    const paintDeck = () => {
      deckCards.forEach((card, i) => {
        const slot = (i - activeClip + deckCards.length) % deckCards.length;
        card.setAttribute("data-slot", String(slot));
      });
      if (deckLabel) deckLabel.textContent = `${activeClip + 1} / ${deckCards.length}`;
    };

    const playClip = () => {
      if (deckPlayBtn) deckPlayBtn.hidden = true;
      deckVideos.forEach((v, i) => {
        if (!v) return;
        if (i === activeClip) {
          v.muted = false;
          try {
            v.currentTime = 0;
          } catch (_) {}
          const p = v.play();
          if (p && typeof p.catch === "function") {
            p.catch(() => {
              // The browser blocked sound autoplay — one tap starts it.
              if (deckPlayBtn) deckPlayBtn.hidden = false;
            });
          }
        } else {
          v.pause();
        }
      });
    };

    const goClip = (next) => {
      activeClip = (next + deckCards.length) % deckCards.length;
      paintDeck();
      playClip();
    };

    deckVideos.forEach((v, i) => {
      if (!v) return;
      v.addEventListener("ended", () => {
        if (i === activeClip) goClip(activeClip + 1);
      });
      v.addEventListener("playing", () => {
        if (deckPlayBtn) deckPlayBtn.hidden = true;
      });
    });

    document.getElementById("videoDeckNext")?.addEventListener("click", () => goClip(activeClip + 1));
    document.getElementById("videoDeckPrev")?.addEventListener("click", () => goClip(activeClip - 1));
    deckPlayBtn?.addEventListener("click", () => {
      const v = deckVideos[activeClip];
      if (!v) return;
      v.muted = false;
      const p = v.play();
      if (p && typeof p.then === "function") {
        p.then(() => {
          if (deckPlayBtn) deckPlayBtn.hidden = true;
        }).catch(() => {});
      }
    });

    paintDeck();
    playClip();
  }
})();
