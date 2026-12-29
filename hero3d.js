/**
 * Dristi Hero 3D Neural Core — powered by Three.js (mrdoob/three.js)
 * Smooth OLED-monochrome WebGL centerpiece with cursor parallax, scroll depth,
 * dark/light theme sync, and automatic pause when offscreen or reduced-motion.
 */
import * as THREE from "https://cdn.jsdelivr.net/npm/three@0.170.0/build/three.module.js";

const canvas = document.getElementById("hero3dCanvas");
const prefersReduced = window.matchMedia("(prefers-reduced-motion: reduce)").matches;

if (canvas && !prefersReduced) {
  let renderer;
  try {
    renderer = new THREE.WebGLRenderer({
      canvas,
      antialias: true,
      alpha: true,
      powerPreference: "high-performance",
    });
  } catch {
    // WebGL unavailable — fail silently, CSS glow remains.
    canvas.style.display = "none";
  }

  if (renderer) {
    renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
    renderer.toneMapping = THREE.ACESFilmicToneMapping;
    renderer.toneMappingExposure = 1.05;

    const scene = new THREE.Scene();
    const camera = new THREE.PerspectiveCamera(42, 1, 0.1, 100);
    camera.position.set(0, 0, 7.6);

    const root = new THREE.Group();
    scene.add(root);

    // 1. Geodesic wireframe neural core (inner + outer lattice)
    const innerGeo = new THREE.IcosahedronGeometry(1.18, 1);
    const innerWireGeo = new THREE.WireframeGeometry(innerGeo);
    const innerMat = new THREE.LineBasicMaterial({
      color: 0xffffff,
      transparent: true,
      opacity: 0.24,
    });
    const innerMesh = new THREE.LineSegments(innerWireGeo, innerMat);
    root.add(innerMesh);

    const coreGeo = new THREE.IcosahedronGeometry(0.76, 3);
    const coreMat = new THREE.MeshPhysicalMaterial({
      color: 0xffffff,
      roughness: 0.2,
      metalness: 0.1,
      transmission: 0.0,
      transparent: true,
      opacity: 0.09,
      wireframe: false,
    });
    const coreSphere = new THREE.Mesh(coreGeo, coreMat);
    root.add(coreSphere);

    // Glowing vertices on geodesic lattice
    const nodeMat = new THREE.PointsMaterial({
      color: 0xffffff,
      size: 0.07,
      transparent: true,
      opacity: 0.85,
      sizeAttenuation: true,
    });
    const nodePoints = new THREE.Points(innerGeo, nodeMat);
    root.add(nodePoints);

    // 2. Three tilted orbital rings (voice + vision + tools)
    const ringConfigs = [
      { r: 2.05, tube: 0.008, rx: 1.15, ry: 0.35, opacity: 0.28 },
      { r: 2.55, tube: 0.006, rx: 0.55, ry: -0.9, opacity: 0.18 },
      { r: 3.1, tube: 0.005, rx: -0.85, ry: 0.65, opacity: 0.12 },
    ];
    const rings = ringConfigs.map((cfg) => {
      const geo = new THREE.TorusGeometry(cfg.r, cfg.tube, 12, 160);
      const mat = new THREE.MeshBasicMaterial({
        color: 0xffffff,
        transparent: true,
        opacity: cfg.opacity,
      });
      const mesh = new THREE.Mesh(geo, mat);
      mesh.rotation.x = cfg.rx;
      mesh.rotation.y = cfg.ry;

      // Small orbiting pulse bead on each ring
      const beadGeo = new THREE.SphereGeometry(0.055, 16, 16);
      const beadMat = new THREE.MeshBasicMaterial({
        color: 0xffffff,
        transparent: true,
        opacity: 0.92,
      });
      const bead = new THREE.Mesh(beadGeo, beadMat);
      bead.position.set(cfg.r, 0, 0);
      mesh.add(bead);

      root.add(mesh);
      return { mesh, mat, beadMat };
    });

    // 3. Ambient constellation particles (lightweight, crisp depth field)
    const COUNT = 180;
    const positions = new Float32Array(COUNT * 3);
    for (let i = 0; i < COUNT; i++) {
      const radius = 2.6 + Math.random() * 5.2;
      const theta = Math.random() * Math.PI * 2;
      const phi = Math.acos(2 * Math.random() - 1);
      positions[i * 3] = radius * Math.sin(phi) * Math.cos(theta);
      positions[i * 3 + 1] = radius * Math.sin(phi) * Math.sin(theta) * 0.72;
      positions[i * 3 + 2] = radius * Math.cos(phi) - 1.2;
    }
    const starGeo = new THREE.BufferGeometry();
    starGeo.setAttribute("position", new THREE.BufferAttribute(positions, 3));
    const starMat = new THREE.PointsMaterial({
      color: 0xffffff,
      size: 0.042,
      transparent: true,
      opacity: 0.45,
      sizeAttenuation: true,
    });
    const stars = new THREE.Points(starGeo, starMat);
    scene.add(stars);

    // Theme sync (dark = crisp silver/white, light = refined obsidian graphite)
    function syncTheme() {
      const isLight = document.documentElement.getAttribute("data-theme") === "light";
      const tint = isLight ? 0x111118 : 0xffffff;
      innerMat.color.setHex(tint);
      innerMat.opacity = isLight ? 0.2 : 0.24;
      coreMat.color.setHex(tint);
      coreMat.opacity = isLight ? 0.06 : 0.09;
      nodeMat.color.setHex(tint);
      nodeMat.opacity = isLight ? 0.65 : 0.85;
      starMat.color.setHex(tint);
      starMat.opacity = isLight ? 0.32 : 0.45;
      rings.forEach(({ mat, beadMat }, idx) => {
        mat.color.setHex(tint);
        mat.opacity = isLight ? ringConfigs[idx].opacity * 0.85 : ringConfigs[idx].opacity;
        beadMat.color.setHex(tint);
        beadMat.opacity = isLight ? 0.75 : 0.92;
      });
    }
    syncTheme();

    const themeObserver = new MutationObserver(syncTheme);
    themeObserver.observe(document.documentElement, {
      attributes: true,
      attributeFilter: ["data-theme"],
    });

    // Resize handler
    function resize() {
      const parent = canvas.parentElement;
      if (!parent) return;
      const w = parent.clientWidth || window.innerWidth;
      const h = parent.clientHeight || window.innerHeight;
      renderer.setSize(w, h, false);
      camera.aspect = w / h;
      // Gently shift core toward the hero right side on desktop, center on mobile
      const desktop = w >= 1024;
      root.position.set(desktop ? 1.65 : 0, desktop ? 0.05 : 0.2, 0);
      root.scale.setScalar(desktop ? 1.0 : 0.72);
      camera.updateProjectionMatrix();
    }
    resize();
    window.addEventListener("resize", resize, { passive: true });

    // Smooth pointer parallax & scroll coupling
    const target = { x: 0, y: 0 };
    const current = { x: 0, y: 0 };
    let scrollFactor = 0;

    window.addEventListener(
      "pointermove",
      (e) => {
        if (e.pointerType !== "mouse") return;
        target.x = (e.clientX / window.innerWidth - 0.5) * 2;
        target.y = (e.clientY / window.innerHeight - 0.5) * 2;
      },
      { passive: true }
    );

    window.addEventListener(
      "scroll",
      () => {
        scrollFactor = Math.min(1.5, window.scrollY / Math.max(window.innerHeight, 600));
      },
      { passive: true }
    );

    // Pause loop when hero scrolls away or tab hidden
    let isVisible = true;
    const visObserver = new IntersectionObserver(
      (entries) => {
        isVisible = entries[0]?.isIntersecting ?? true;
      },
      { threshold: 0 }
    );
    visObserver.observe(canvas.parentElement || canvas);
    document.addEventListener("visibilitychange", () => {
      if (!document.hidden && isVisible) lastTime = performance.now();
    });

    let lastTime = performance.now();
    let elapsed = 0;

    function animate(now) {
      requestAnimationFrame(animate);
      if (!isVisible || document.hidden) return;

      const dt = Math.min(0.05, (now - lastTime) / 1000);
      lastTime = now;
      elapsed += dt;

      // Damped easing toward pointer
      current.x += (target.x - current.x) * 0.045;
      current.y += (target.y - current.y) * 0.045;

      // Breathing core motion
      const pulse = 1 + Math.sin(elapsed * 1.45) * 0.035;
      coreSphere.scale.setScalar(pulse);
      innerMesh.rotation.y = elapsed * 0.14 + current.x * 0.35;
      innerMesh.rotation.x = elapsed * 0.08 + current.y * 0.25 + scrollFactor * 0.45;
      nodePoints.rotation.copy(innerMesh.rotation);

      // Orbital rings at staggered speeds
      rings[0].mesh.rotation.z = elapsed * 0.32;
      rings[1].mesh.rotation.z = -elapsed * 0.22;
      rings[2].mesh.rotation.z = elapsed * 0.15;

      root.rotation.y = current.x * 0.18;
      root.rotation.x = -current.y * 0.12 + scrollFactor * 0.16;
      root.position.y = (window.innerWidth >= 1024 ? 0.05 : 0.2) - scrollFactor * 0.85;

      stars.rotation.y = elapsed * 0.02 + current.x * 0.05;
      stars.rotation.x = current.y * 0.03 + scrollFactor * 0.08;

      renderer.render(scene, camera);
    }

    requestAnimationFrame(animate);
  }
}
