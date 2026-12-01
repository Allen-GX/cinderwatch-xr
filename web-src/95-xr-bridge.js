
// PICO Spatial Volume XR Bridge (runs inside Cinderwatch closure with full access to G, R, CAM, UI, AU, BIOMES)
(function initXrBridge() {
  const statePayload = () => {
    const bioIdx = G.B && G.B.bio ? BIOMES.indexOf(G.B.bio) : 0;
    return {
      wave: G.B ? waveNumber() : 1,
      lives: G.lives || 0,
      gold: Math.floor(G.gold || 0),
      slain: G.slain || 0,
      phase: G.phase || 'play',
      manual: !!UI.manual,
      paused: !!G.paused,
      speed: G.speed || 1,
      muted: !!AU.muted,
      audioReady: !!AU.ready,
      camManual: !!CAM.man,
      callable: G.phase === 'play' && !G.spawning && !G.bossWave && G.nextIn > 0.4,
      biomeIndex: bioIdx >= 0 ? bioIdx : 0,
      biomeName: G.B && G.B.bio ? G.B.bio.name : 'Ashen Pass',
      fps: R.fpsText || '',
      menuOpen: !!UI.menu,
      towers: G.towers ? G.towers.length : 0,
    };
  };

  window.__cwXR = {
    hover(nx, ny) {
      if (!R.dw || !R.dh) return;
      UI.xrHover(clamp(nx, 0, 1) * R.dw, clamp(ny, 0, 1) * R.dh);
    },
    leave() {
      UI.xrLeave();
    },
    zoomScroll(delta) {
      UI.xrZoom(delta);
    },
    toggleCommand() {
      if (!AU.ready) AU.unlock();
      UI.toggleCommand();
      pushState();
    },
    togglePause() {
      if (!AU.ready) AU.unlock();
      UI.togglePause();
      pushState();
    },
    cycleSpeed() {
      if (!AU.ready) AU.unlock();
      UI.cycleSpeed();
      pushState();
    },
    callWave() {
      if (!AU.ready) AU.unlock();
      UI.callWave();
      pushState();
    },
    zoomIn() {
      if (!AU.ready) AU.unlock();
      camZoomBy(1.45);
      pushState();
    },
    zoomOut() {
      if (!AU.ready) AU.unlock();
      camZoomBy(1 / 1.45);
      pushState();
    },
    followFight() {
      if (!AU.ready) AU.unlock();
      camReset();
      sfx('uiClick', CAM.x, CAM.z, 0.6);
      pushState();
    },
    toggleMute() {
      UI.toggleMute();
      pushState();
    },
    switchBiome(targetIndex) {
      if (!AU.ready) AU.unlock();
      const idx = ((targetIndex | 0) % BIOMES.length + BIOMES.length) % BIOMES.length;
      if (G.phase === 'crumble' || G.phase === 'rise') return;
      if (G.paused) G.paused = false;
      UI.closeMenu();
      BIOME.start = idx - G.boardIndex;
      setPhase('crumble');
      pushState();
    },
    openPadMenu(padIndex) {
      if (!G.B || !G.B.pads || !G.B.pads.length || G.phase !== 'play') return false;
      const pad = G.B.pads[clamp(padIndex | 0, 0, G.B.pads.length - 1)];
      if (!pad) return false;
      const p = UI.proj(pad.x, pad.y + (pad.tower ? 1.2 : 0.1), pad.z);
      UI.xrHover(p.x, p.y);
      UI.setManual(true);
      UI.menu = { pad, tower: pad.tower, t: 0, focus: 0, sel: null, sellArm: false };
      sfx('uiHover', pad.x, pad.z, 0.9);
      pushState();
      return true;
    },
    unlockAudio() {
      try { if (!AU.ready) AU.unlock(); } catch (e) {}
    },
    getState() {
      return statePayload();
    },
  };

  function pushState() {
    try {
      if (window.CinderwatchAndroid && typeof window.CinderwatchAndroid.onState === 'function') {
        window.CinderwatchAndroid.onState(JSON.stringify(statePayload()));
      }
    } catch (e) {}
  }

  // Auto-unlock procedural Web Audio (works cleanly in Android WebView with mediaPlaybackRequiresUserGesture=false)
  setTimeout(() => {
    try { if (!AU.ready) AU.unlock(); } catch (e) {}
    pushState();
  }, 600);

  // Publish live state to native PICO SpatialUI Augment dock at 4 Hz
  setInterval(pushState, 250);
})();
