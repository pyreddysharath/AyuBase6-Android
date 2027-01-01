/* AyuBase6 Android bridge.
   Loaded first in the Android app only (scripts/prepare-www.mjs adds it). Outside the app it does nothing.
   - Notifications: the web Notification API is provided by the phone (AyuReminders native plugin).
   - Reminders: the rules the app already builds (ayuPush.buildRules) are handed to the phone, which
     schedules them with Android alarms, so they arrive when the app is closed and after a restart.
   - No web push and no service worker in the app; content lists and announcements are read live from the site. */
(function(){
  var C = window.Capacitor;
  var isNative = !!(C && (typeof C.isNativePlatform === 'function' ? C.isNativePlatform() : C.platform === 'android'));
  var state = window.ayuNative = { native:false, active:false, exact:true, next:null, error:'' };
  if(!isNative) return;
  var P = (typeof C.registerPlugin === 'function') ? C.registerPlugin('AyuReminders') : (C.Plugins && C.Plugins.AyuReminders);
  if(!P) return;
  state.native = true;
  // The person's saved data lives in their own Google Drive (hidden app folder). The page does the saving (src/care/0623 of the web app); the phone only hands over the access token.
  var driveTok = null, driveAt = 0, driveNo = 0, driveInt = false;
  function driveToken(ui){
    return P.driveToken ? P.driveToken({ ui:!!ui }).then(function(r){ if(r && r.token){ driveTok = r.token; driveAt = Date.now(); driveNo = 0; return r.token; } if(r && r.error === 'cancelled') driveNo = Date.now(); if(r && r.error === 'interrupted') driveInt = true; return null; }, function(){ return null; }) : Promise.resolve(null);
  }
  window.ayuDriveAuth = { native:true, granted:function(){ return true; },
    reset:function(){ driveNo = 0; },
    ask:function(again){
      if(driveNo && Date.now() - driveNo < 6 * 3600e3) return Promise.reject(new Error('later'));   // said no a moment ago: not asked again for a few hours (the cloud switch asks again at once)
      return driveToken(true).then(function(t){
        // the person switched apps while Google's permission screen was open: Android closed it, which is not a refusal. Asked once more on return (a second interruption counts as no).
        if(!t && driveInt && !again){ driveInt = false; return new Promise(function(ok){ setTimeout(ok, 500); }).then(function(){ return window.ayuDriveAuth.ask(true); }); }
        if(!t){ if(driveInt){ driveInt = false; driveNo = Date.now(); } throw new Error('no'); }
        try{ if(window.ayuCloud) window.ayuCloud.resume(); }catch(e){} return { ok:true }; });
    } };
  (function w(){
    if(window.ayuDrive && window.ayuDrive.setToken) window.ayuDrive.setToken(function(force){ if(!force && driveTok && Date.now() - driveAt < 45 * 60 * 1000) return Promise.resolve(driveTok); return driveToken(false); });
    else setTimeout(w, 300);
  })();
  // Admin > Preview: the festival wish as a real notification now ({ ok:false } = notifications are off)
  window.ayuOccWish = function(msg, wish, emojis){ return P.occasionPreviewWish ? P.occasionPreviewWish({ msg:String(msg||''), wish:String(wish||''), emojis:JSON.stringify(Array.isArray(emojis)?emojis:[]) }) : Promise.resolve({ ok:false, error:'unavailable' }); };
  // Real Google sign-in and the plan record (Firebase): the page uses it when the build has Firebase (available is true)
  window.ayuAuth = {
    state: function(){ return P.authState ? P.authState() : Promise.resolve({ available:false }); },
    signIn: function(){ return P.authSignIn ? P.authSignIn() : Promise.resolve({ available:false, error:'unavailable' }); },
    deleteAccount: function(){ return P.authDeleteAccount ? P.authDeleteAccount() : Promise.resolve({ error:'unavailable' }); },
    signOut: function(){ return P.authSignOut ? P.authSignOut() : Promise.resolve({ signed:false }); },
    // the person's app data in their Google account (see the page's cloud sync)
    cloudLoad: function(){ return P.cloudLoad ? P.cloudLoad() : Promise.resolve({ error:'unavailable' }); },
    cloudSave: function(data, enc){ return P.cloudSave ? P.cloudSave({ data:data, enc:enc||'raw' }) : Promise.resolve({ error:'unavailable' }); },
    cloudPrefLoad: function(){ return P.cloudPrefLoad ? P.cloudPrefLoad() : Promise.resolve({ error:'unavailable' }); },
    cloudPrefSave: function(on){ return P.cloudPrefSave ? P.cloudPrefSave({ on:!!on }) : Promise.resolve({ error:'unavailable' }); },
    cloudDelete: function(){ return P.cloudDelete ? P.cloudDelete() : Promise.resolve({ error:'unavailable' }); },
    // Admin only: the grants table (Firestore rules decide who may)
    grantsList: function(){ return P.grantsList ? P.grantsList() : Promise.resolve({ error:'unavailable' }); },
    grantSave: function(o){ return P.grantSave ? P.grantSave(o) : Promise.resolve({ error:'unavailable' }); },
    grantDelete: function(email){ return P.grantDelete ? P.grantDelete({ email:email }) : Promise.resolve({ error:'unavailable' }); },
    adminStats: function(){ return P.adminStats ? P.adminStats() : Promise.resolve({ error:'unavailable' }); },
    trialsFind: function(q){ return P.trialsFind ? P.trialsFind({ q:q||'' }) : Promise.resolve({ error:'unavailable' }); },
    trialsByDate: function(o){ o=o||{}; return P.trialsByDate ? P.trialsByDate({ field:(o.field==='endAt'||o.field==='blockedAt')?o.field:'start', from:o.from||0, to:o.to||0, afterT:(o.after&&o.after.t)||0, afterId:(o.after&&o.after.id)||'', n:o.n||20 }) : Promise.resolve({ error:'unavailable' }); },
    trialsBackfill: function(after){ return P.trialsBackfill ? P.trialsBackfill({ after:after||'' }) : Promise.resolve({ error:'unavailable' }); },
    extendedList: function(){ return P.extendedList ? P.extendedList() : Promise.resolve({ error:'unavailable' }); },
    trialsDelete: function(items){ return P.trialsDelete ? P.trialsDelete({ items:items||[] }) : Promise.resolve({ error:'unavailable' }); },
    trialsBlock: function(items,on){ return P.trialsBlock ? P.trialsBlock({ items:items||[], on:!!on }) : Promise.resolve({ error:'unavailable' }); },
    trialExtend: function(o){ return P.trialExtend ? P.trialExtend(o||{}) : Promise.resolve({ error:'unavailable' }); },
    deletedList: function(after,n){ return P.deletedList ? P.deletedList({ after:after||'', n:n||10 }) : Promise.resolve({ error:'unavailable' }); },
    trialsSorted: function(o){ o=o||{}; var a=o.after||{}; return P.trialsSorted ? P.trialsSorted({ field:(o.field==='endAt'||o.field==='nameLower')?o.field:'start', dir:o.dir==='desc'?'desc':'asc', afterT:o.field==='nameLower'?0:(a.v||0), afterS:o.field==='nameLower'?String(a.v||''):'', afterId:a.id||'', n:o.n||10 }) : Promise.resolve({ error:'unavailable' }); },
    trialsPage: function(after,n){ return P.trialsPage ? P.trialsPage({ after:after||'', n:n||10 }) : Promise.resolve({ error:'unavailable' }); },
    subsPage: function(after,n){ return P.subsPage ? P.subsPage({ after:after||'', n:n||10 }) : Promise.resolve({ error:'unavailable' }); },
    ghTokenExpiry: function(t){ return P.ghTokenExpiry ? P.ghTokenExpiry({ token:t||'' }) : Promise.resolve({ error:'unavailable' }); },
    msgNative: function(){ return P.msgNative ? P.msgNative() : Promise.resolve({ error:'unavailable' }); },
    msgNativeClear: function(){ return P.msgNativeClear ? P.msgNativeClear() : Promise.resolve({}); },
    trialsByEmails: function(list){ return P.trialsByEmails ? P.trialsByEmails({ emails:list||[] }) : Promise.resolve({ error:'unavailable' }); },
    subsFind: function(q){ return P.subsFind ? P.subsFind({ q:q||'' }) : Promise.resolve({ error:'unavailable' }); },
    subSave: function(o){ return P.subSave ? P.subSave(o||{}) : Promise.resolve({ error:'unavailable' }); }
  };
  // Google Play subscription: { available, active, expiry, renewing }; available is false until a subscription id is set in AyuBilling.java
  window.ayuBilling = {
    state: function(){ return P.billingState ? P.billingState() : Promise.resolve({ available:false }); },
    buy: function(product){ return P.billingBuy ? P.billingBuy({ product:product||'' }) : Promise.resolve({ available:false, error:'unavailable' }); }
  };
  // Free-trial notices (7, 3 and 1 days before the end, and at the end): the page hands over the end time
  window.ayuTrialNotices = function(end, on){ try{ if(P.trialNotices) P.trialNotices({ end:Number(end)||0, on:!!on }); }catch(e){} };
  window.ayuSubNotices = function(end, renew, src, on){ try{ if(P.subNotices) P.subNotices({ end:Number(end)||0, renew:!!renew, src:String(src||'play'), on:!!on, grace:cfgNum('subscription.graceDays', 3, 1, 7), n7:cfgOn('subscription.notice7Days', true), n1:cfgOn('subscription.notice1Day', true), nday:cfgOn('subscription.noticeLastDay', true), nend:cfgOn('subscription.noticeEndDay', true) }); }catch(e){} };
  function noop(){}
  function ls(k, v){ try{ if(arguments.length > 1) localStorage.setItem(k, v); else return localStorage.getItem(k); }catch(e){} }

  // ── Web content: lists and announcements come from the live site, falling back to the bundled copy ──
  var LIVE = window.AYU_LIVE_BASE || 'https://ayubase6.com/';
  var LIVE_RE = /^(content\/.+\.json|config\/OurOtherSites\.json|config\/android-app\.json)(\?.*)?$/;
  var origFetch = window.fetch;
  function relPath(u){
    u = String(u || '');
    var base = location.origin + '/';
    if(u.indexOf(base) === 0) u = u.slice(base.length);
    return u.replace(/^\.\//, '');
  }
  // The last copy of each list read from the site is kept, so the app knows its videos (and saved copies) offline.
  var JSON_CACHE = 'ayubase6-app-lists';
  function liveJson(rel, init){
    var url = LIVE + rel.replace(/\?.*$/, '');
    return origFetch.call(window, LIVE + rel, init).then(function(r){
      if(r.ok && 'caches' in window){ var copy = r.clone(); caches.open(JSON_CACHE).then(function(c){ return c.put(url, copy); }).catch(noop); }
      return r;
    }).catch(function(err){
      if(/^config\/android-app\.json/.test(rel)) throw err;   // the update check must say when it could not reach the site
      var fromCache = ('caches' in window) ? caches.open(JSON_CACHE).then(function(c){ return c.match(url); }).catch(function(){ return null; }) : Promise.resolve(null);
      return fromCache.then(function(hit){ return hit || origFetch.call(window, rel, init); });
    });
  }
  window.fetch = function(input, init){
    try{
      if(typeof input === 'string'){
        var rel = relPath(input);
        if(LIVE_RE.test(rel)) return liveJson(rel, init);
        // "Save again" asks for a fresh copy with a header meant for the website's service worker; to the live
        // site from the app that header would block the download, so a plain fresh request is made instead.
        if(input.indexOf(LIVE) === 0 && init && init.headers && init.headers['x-ayu-refresh']){
          var copy = {}; for(var k in init) if(k !== 'headers') copy[k] = init[k];
          copy.cache = 'reload';
          return origFetch.call(window, input, copy);
        }
      }
    }catch(e){}
    return origFetch.apply(window, arguments);
  };

  // ── Saved videos (Body → Save for offline) play from the phone ──
  // The web app saves them in its storage (cache "ayubase6-media-v2"); on the website its service worker plays them
  // from there. The app has no service worker, so media addresses are switched to the saved copies directly.
  var MEDIA_CACHE = 'ayubase6-media-v2', MEDIA_RE = /\/content\/.+\/media\//, saved = {};
  function mediaKey(u){ try{ var x = new URL(u, document.baseURI); return x.origin + x.pathname; }catch(e){ return ''; } }
  function isMedia(u){ return typeof u === 'string' && u.indexOf(LIVE) === 0 && MEDIA_RE.test(u); }
  function savedUrl(u){ var s = isMedia(u) && saved[mediaKey(u)]; return s || null; }
  function swapEl(el){
    ['src', 'poster'].forEach(function(a){
      var v = el.getAttribute && el.getAttribute(a); if(!v) return;
      var l = savedUrl(v); if(l && v !== l){ el.setAttribute('data-ayu-' + a, v); origSetAttr.call(el, a, l); }
    });
  }
  function swapAll(root){
    try{ (root || document).querySelectorAll('video[src],video[poster],source[src],img[src]').forEach(swapEl); }catch(e){}
  }
  var loading = null;
  function loadSaved(){
    if(!('caches' in window)) return Promise.resolve();
    if(loading) return loading;
    loading = caches.open(MEDIA_CACHE).then(function(c){
      return c.keys().then(function(reqs){
        var next = {};
        return Promise.all(reqs.map(function(rq){
          return c.match(rq).then(function(r){ return r && r.ok !== false ? r.blob() : null; }).then(function(b){
            var k = mediaKey(rq.url); if(!b || !k) return;
            next[k] = URL.createObjectURL(b);   // old addresses are kept, so a video playing now keeps playing
          });
        })).then(function(){ saved = next; });
      });
    }).catch(noop).then(function(){ loading = null; swapAll(); });
    return loading;
  }
  state.reloadSaved = loadSaved;
  // The web app compares a saved video's "saved at" time with the site's file time to ask "save again" after a change.
  // From the app the site's own date is hidden (another address), so the time of saving is written on the saved copy.
  try{
    var origPut = Cache.prototype.put;
    Cache.prototype.put = function(req, resp){
      try{
        var u = typeof req === 'string' ? req : (req && req.url);
        if(isMedia(u) && resp && !resp.headers.get('date')){
          var h = new Headers();
          ['content-type', 'content-length', 'last-modified'].forEach(function(k){ var v = resp.headers.get(k); if(v) h.set(k, v); });
          h.set('date', new Date().toUTCString());
          resp = new Response(resp.body, { status:resp.status, statusText:resp.statusText, headers:h });
        }
      }catch(e){}
      return origPut.call(this, req, resp);
    };
  }catch(e){}
  // Like the website: a video that has played once is kept, so it plays without internet next time.
  function keep(u){
    if(!isMedia(u) || savedUrl(u) || !('caches' in window)) return;
    var key = mediaKey(u);
    origFetch.call(window, u).then(function(r){
      if(!r.ok) return;
      return caches.open(MEDIA_CACHE).then(function(c){ return c.put(key, r.clone()); }).then(function(){ return r.blob(); })
        .then(function(b){ saved[key] = URL.createObjectURL(b); });
    }).catch(noop);
  }
  document.addEventListener('playing', function(e){
    var v = e.target; if(!v || !v.tagName) return;
    keep(v.currentSrc || v.src);
    if(v.poster) keep(v.getAttribute('data-ayu-poster') || v.poster);   // its preview image too
  }, true);
  var origSetAttr = Element.prototype.setAttribute;
  Element.prototype.setAttribute = function(name, value){
    if((name === 'src' || name === 'poster') && /^(VIDEO|SOURCE|IMG)$/.test(this.tagName)){
      var l = savedUrl(String(value)); if(l){ origSetAttr.call(this, 'data-ayu-' + name, value); value = l; }
    }
    return origSetAttr.call(this, name, value);
  };
  [[HTMLMediaElement.prototype, 'src'], [HTMLVideoElement.prototype, 'poster'], [HTMLImageElement.prototype, 'src'], [HTMLSourceElement.prototype, 'src']].forEach(function(p){
    var d = Object.getOwnPropertyDescriptor(p[0], p[1]); if(!d || !d.set) return;
    Object.defineProperty(p[0], p[1], { configurable:true, enumerable:d.enumerable, get:d.get,
      set:function(v){ var l = savedUrl(String(v)); d.set.call(this, l || v); } });
  });
  try{
    new MutationObserver(function(list){
      list.forEach(function(m){ m.addedNodes && m.addedNodes.forEach(function(n){ if(n.nodeType === 1){ if(/^(VIDEO|SOURCE|IMG)$/.test(n.tagName)) swapEl(n); swapAll(n); } }); });
    }).observe(document.documentElement, { childList:true, subtree:true });
  }catch(e){}
  loadSaved();   // early, so videos drawn at start already use the saved copies

  // ── The app is "installed": no install prompts, and no service worker (the phone handles notifications) ──
  var origMM = window.matchMedia;
  window.matchMedia = function(q){
    if(/display-mode\s*:\s*standalone/.test(String(q))) return { matches:true, media:String(q), onchange:null, addListener:noop, removeListener:noop, addEventListener:noop, removeEventListener:noop, dispatchEvent:function(){ return false; } };
    return origMM.call(window, q);
  };
  try{ delete Navigator.prototype.serviceWorker; }catch(e){}
  try{ if('serviceWorker' in navigator) Object.defineProperty(navigator, 'serviceWorker', { value:undefined, configurable:true }); }catch(e){}

  // ── Notification API backed by the phone ──
  var PERM_KEY = 'ayuAndroidNotifPerm';
  var perm = ls(PERM_KEY) || 'default';
  function mapPerm(s){ return s === 'granted' ? 'granted' : (s === 'denied' ? 'denied' : 'default'); }
  function setPerm(p){ if(p !== perm){ perm = p; ls(PERM_KEY, p); setTimeout(sync, 50); try{ if(typeof refreshNotifStatusUI === 'function') refreshNotifStatusUI(); }catch(e){} } }
  function accent(){
    // Same way as the web app's sectionTheme(): the open section's colour, read as a computed colour.
    try{
      var el = document.createElement('i'); el.style.color = 'var(--footer-accent,#6f9a1c)'; document.body.appendChild(el);
      var m = (getComputedStyle(el).color.match(/[\d.]+/g) || []).slice(0, 3).map(Number); el.remove();
      if(m.length === 3) return '#' + m.map(function(v){ v = Math.max(0, Math.min(255, Math.round(v))); return (v < 16 ? '0' : '') + v.toString(16); }).join('');
    }catch(e){}
    return '';
  }
  // Reminders the phone already schedules: the app's own timer for these stays quiet, so nothing arrives twice.
  var SCHEDULED_TAG = /^(nudge-custom-|ayubase6-custom-|nudge-med)/;
  function AyuNotification(title, opts){
    opts = opts || {};
    this.title = String(title || ''); this.body = String(opts.body || ''); this.tag = String(opts.tag || ''); this.data = opts.data || null; this.onclick = null;
    if(state.active && !opts.silent && SCHEDULED_TAG.test(this.tag)){ this.tag = ''; return; }
    var key = this.tag || ('note-' + Date.now());
    this.tag = key;
    // Colours follow the section the notification belongs to (Reminders teal, Checks amber);
    // the Help test, which belongs to no section, takes the colour of the section that is open.
    var section = (opts.data && opts.data.section) || '', tapKey = (opts.data && opts.data.key) || '';
    var own = (section === 'alerts' || section === 'routines') && tapKey !== 'test';
    P.show({ key:key, title:this.title, body:this.body, silent:!!opts.silent, color:own ? '' : accent(),
             section:section, tapKey:tapKey, previewLike:String((opts.data && opts.data.previewLike) || ''),
             vibrate:(opts.data && opts.data.previewLike && window.ayuVibrate) ? !!window.ayuVibrate.on(opts.data.previewLike === 'mind' ? 'mind' : tapKey) : true }).catch(noop);
  }
  AyuNotification.prototype.close = function(){ if(this.tag) P.cancel({ key:this.tag }).catch(noop); };
  AyuNotification.prototype.addEventListener = noop;
  AyuNotification.prototype.removeEventListener = noop;
  Object.defineProperty(AyuNotification, 'permission', { get:function(){ return perm; } });
  AyuNotification.maxActions = 0;
  AyuNotification.requestPermission = function(cb){
    return P.requestPermissions().then(function(r){ setPerm(mapPerm(r && r.notifications)); return perm; }, function(){ return perm; })
      .then(function(p){ if(typeof cb === 'function'){ try{ cb(p); }catch(e){} } refreshStatus(); setTimeout(showBlockedCard, 800); return p; });
  };
  try{ window.Notification = AyuNotification; }catch(e){}
  if(window.Notification !== AyuNotification){ try{ Object.defineProperty(window, 'Notification', { value:AyuNotification, configurable:true, writable:true }); }catch(e){} }

  // ── Hand the reminder rules to the phone ──
  var lastSent = null, busy = false, again = false;
  // Reminders repeat every N minutes from the From time of their hours (the first ring is at From, the last on or before To),
  // the same as on the website: no "anchor" is sent, so the phone counts from From. (Until 7 Dec 2026 the count started from the
  // moment a reminder was turned on or changed, which scattered the first times.)
  var ANCHOR_KEY = 'ayuAndroidRemAnchor';
  function addAnchors(rules){
    try{ if(ls(ANCHOR_KEY)) ls(ANCHOR_KEY, ''); }catch(e){}   // the old per-reminder moments are not used any more
    return rules;
  }
  // "Next:" under Eyes, Walk and Water shows the time the phone will actually ring (counted from that moment).
  function nextFromAnchor(key, fromMs){
    var rules = currentRules(), r = null;
    (rules && rules.reminders || []).forEach(function(x){ if(x.key === key) r = x; });
    if(!r || !(r.every > 0) || !r.anchor) return null;
    var a = r.from, b = r.to;
    if(a == null || b == null || a === b){ a = 0; b = 1439; }
    var anchorMin = Math.floor(r.anchor / 60000), every = Math.floor(r.every);
    var t = Math.floor(fromMs / 60000) + 1;
    t += ((every - ((t - anchorMin) % every)) % every + every) % every;   // first minute after now on the count
    if(t <= anchorMin) t = anchorMin + every;
    for(var n = 0; n < 4000; n++, t += every){
      var d = new Date(t * 60000), m = d.getHours() * 60 + d.getMinutes();
      if(Array.isArray(r.days) && r.days.length && r.days.indexOf(d.getDay()) < 0) continue;
      var inside = a < b ? (m >= a && m <= b) : (m >= a || m <= b);
      if(inside) return t * 60000;
    }
    return null;
  }
  function useAnchorForNext(){
    var slots = window.ayuReminderSlots;
    if(!slots || typeof slots.next !== 'function' || slots.next.__ayuAnchor) return;
    var orig = slots.next;
    slots.next = function(key, fromMs){
      if(state.active){ var t = nextFromAnchor(key, fromMs || Date.now()); if(t) return t; }
      return orig.apply(this, arguments);
    };
    slots.next.__ayuAnchor = true;
  }
  // Alarms (Checks → Alarm at the start time, Reminders → Alarm at its own time) travel with the rules, so the phone rings them.
  // They work on their own: with every other reminder off, the rules carry only the alarms.
  function alarmList(){ try{ return (typeof window.ayuAlarmList === 'function') ? (window.ayuAlarmList() || []) : []; }catch(e){ return []; } }
  function addAlarm(rules){
    var list = alarmList().map(function(a){
      return { id:String(a.id), on:true, at:+a.at, days:a.days, title:a.title, body:a.body, section:a.section === 'alerts' ? 'alerts' : 'routines',
               tone:a.tone, ring:+a.ring||0, snoozeMin:+a.snoozeMin||10, snoozeMax:+a.snoozeMax||0, keys:a.keys === 'snooze' ? 'snooze' : 'stop', lock:a.lock === 'stop' ? 'stop' : 'snooze', bSnooze:a.bSnooze, bStop:a.bStop, bUp:a.bUp,
               vibrate:a.vibrate !== false, once:a.once || undefined };   // once: "Only once" rings on that date only
    });
    if(!list.length) return rules;
    if(!rules) rules = { v:1, tz:(function(){ try{ return Intl.DateTimeFormat().resolvedOptions().timeZone; }catch(e){ return ''; } })(), phone:true, reminders:[], exercise:null, checks:null, custom:[] };
    rules.alarms = list;
    try{ rules.alarmTap = localStorage.getItem('ayuAlarmTap') === 'app' ? 'app' : 'clock'; }catch(e){}   // what tapping the phone's time opens (the phone's Clock unless AyuBase6 is chosen)
    return rules;
  }
  state.muteSet = function(o){ return (P.muteSet ? P.muteSet({ until: Number(o && o.until) || 0 }) : Promise.resolve()).catch(noop); };   // Mute notifications: 0 = not muted
  state.previewTone = function(tone){ return P.previewTone({ tone:String(tone || 'rise') }); };
  state.stopPreview = function(){ return P.stopPreview().catch(noop); };
  state.saveTone = function(b64){ return P.saveTone({ base64:b64 }); };
  if(typeof P.listTones === 'function') state.listTones = function(){ return P.listTones().then(function(r){ return (r && r.tones) || []; }); };   // the phone's alarm sounds and ringtones
  document.addEventListener('ayu-alarm-changed', function(){
    // an alarm needs notifications allowed (its screen and buttons come through one)
    if(alarmList().length && perm !== 'granted'){ try{ window.Notification.requestPermission(); }catch(e){} }
    setTimeout(function(){ sync(true); }, 100);
  });
  // Plan test mode (off by default): while the plan is locked the page keeps only the free allowance in the rules
  function planFilter(r){ try{ return (typeof window.ayuPlanFilter === 'function') ? window.ayuPlanFilter(r) : r; }catch(e){ return r; } }
  function currentRules(){
    try{ return planFilter(addVibrate(addAlarm(addAnchors((window.ayuPush && typeof ayuPush.buildRules === 'function') ? ayuPush.buildRules() : null)))); }catch(e){ return null; }
  }
  // Vibrate switches (Checks, Health Breaks and each section, each Personal Reminder) go to the phone only, not to the server rules.
  function addVibrate(rules){
    try{ if(rules && typeof window.ayuVibrateApply === 'function') window.ayuVibrateApply(rules); }catch(e){}
    return rules;
  }
  function sync(force){
    if(busy){ again = true; return; }
    var rules = currentRules();
    var body = JSON.stringify(rules);
    if(body === lastSent && force !== true) return;
    busy = true;
    P.setRules({ rules:rules }).then(function(r){
      lastSent = body; state.active = !!rules; state.error = '';
      state.next = (r && r.next) || null; state.exact = !(r && r.exact === false);
      showExactCard(); showBatteryCard();
    }).catch(function(e){ lastSent = null; state.error = String(e && e.message || e); })
      .then(function(){ busy = false; if(again){ again = false; setTimeout(sync, 0); } });
  }
  state.sync = function(){ sync(true); };
  // Settings → Notifications button: Android lets only its own settings page turn the permission on or off
  state.previewAlarm = function(o){ return typeof P.previewAlarm === 'function' ? P.previewAlarm(o || {}) : Promise.reject(new Error('old app')); };
  state.openNotifSettings = function(){ return P.openNotificationSettings().catch(noop); };
  // Settings → Block notifications: Android 13+ gives up the permission (the app closes); older phones open the settings page
  if(typeof P.disableNotifications === 'function') state.disableNotifs = function(){ return P.disableNotifications(); };
  // Help's check: ringer, volumes, Do Not Disturb, channels, exact alarms, battery, a force stop when the app was last closed
  if(typeof P.soundCheck === 'function') state.soundCheck = function(){ return P.soundCheck(); };
  state.openFullScreen = function(){ return typeof P.openFullScreenSettings === 'function' ? P.openFullScreenSettings().catch(noop) : Promise.resolve(); };
  state.openPermission = function(page){ return typeof P.openPermissionPage === 'function' ? P.openPermissionPage({ page: page }).catch(noop) : Promise.resolve(false); };   // Setup tab: the item's own Android page, also when it is already allowed
  state.openExact = function(){ return P.openExactAlarmSettings().catch(noop); };
  // Settings → Notifications → System: the phone's permission states in one call, and the app's own Android page (Battery is one tap from there)
  state.sysState = function(){ return P.checkPermissions().catch(function(){ return null; }); };
  state.openAppSettings = function(){ return typeof P.openAppSettings === 'function' ? P.openAppSettings().catch(noop) : Promise.resolve(); };
  state.openBattery = function(){ return typeof P.openBatterySettings === 'function' ? P.openBatterySettings().catch(noop) : Promise.resolve(); };
  // Clock: the page's timer / stopwatch / World Clock state goes to the phone (live notifications with buttons, the timer's alarm)
  if(typeof P.clockSet === 'function' && typeof P.clockGet === 'function'){
    state.clockSet = function(o){ return P.clockSet(o || {}); };
    state.clockGet = function(){ return P.clockGet(); };
    try{ P.addListener('clockChanged', function(){ try{ window.dispatchEvent(new Event('ayu-clock-native')); }catch(e){} }); }catch(e){}
  }
  // Speak: the phone's own voices and a preview (reminders are read out by the phone, also with the app closed)
  if(typeof P.ttsVoices === 'function'){
    state.tts = {
      voices: function(){ return P.ttsVoices().then(function(r){ return (r && r.voices) || []; }); },
      say: function(text, voice, lang){ return P.ttsSay({ text:String(text || ''), voice:String(voice || ''), lang:String(lang || '') }); }
    };
  }
  // Backup to the person's Google account (Android key/value backup of one data copy)
  if(typeof P.backupSave === 'function' && typeof P.backupLoad === 'function'){   // only on an app build that has them
    state.backupSave = function(data){ return P.backupSave({ data:String(data) }); };
    state.backupLoad = function(){ return P.backupLoad(); };
    state.backupClear = function(){ return typeof P.backupClear === 'function' ? P.backupClear() : Promise.resolve(); };
  }
  state.snoozed = {};
  state.rearmWake = function(o){ o = o || {}; return typeof P.rearmWake === 'function' ? P.rearmWake({ keepRef: o.keepRef !== false, resetDay: !!o.resetDay }).catch(noop) : Promise.resolve(); };   // keepRef: today's "You woke up at" stays; resetDay: the first check may come up again today   // the wake-up time was picked again: the alarm rings again today
  state.wakeForget = function(){ return typeof P.wakeForget === 'function' ? P.wakeForget().catch(noop) : Promise.resolve(); };   // the "You woke up at" note was closed
  state.snoozeCancel = function(key){ try{ delete state.snoozed[key]; }catch(e){} return typeof P.snoozeCancel === 'function' ? P.snoozeCancel({ key:String(key || '') }).catch(noop) : Promise.resolve(); };
  function setSnoozed(o){
    o = (o && typeof o === 'object') ? o : {};
    if(JSON.stringify(o) === JSON.stringify(state.snoozed)) return;
    state.snoozed = o; try{ window.dispatchEvent(new Event('ayu-alarm-snoozed')); }catch(e){}
  }
  try{ P.addListener('alarmChanged', function(){ refreshStatus(); }); }catch(e){}
  function refreshStatus(){
    return P.checkPermissions().then(function(r){
      setPerm(mapPerm(r && r.notifications));
      setSnoozed(r && r.snoozed);
      if(r && r.wakeActual && typeof window.ayuWakeActual === 'function'){ try{ window.ayuWakeActual(r.wakeActual); }catch(e){} }   // when the person got up today
      if(r && r.wakeShift && r.wakeShift.min > 0 && typeof window.ayuWakeShift === 'function'){   // the wake-up alarm was snoozed while the app was closed
        try{ window.ayuWakeShift(+r.wakeShift.min, String(r.wakeShift.day || '')); }catch(e){}
        if(typeof P.wakeShiftClear === 'function') P.wakeShiftClear().catch(noop);
      }
      var ex = !(r && r.exactAlarm === false);
      if(ex !== state.exact){ state.exact = ex; sync(true); }
      if(r && typeof r.batteryUnrestricted === 'boolean') state.battery = r.batteryUnrestricted || r.bgAllowed === true;   // allowed on the phone's own background page counts too (some phones use that page, so the standard check still says no)
      showExactCard(); showBlockedCard(); showBatteryCard();
      return r;
    }).catch(noop);
  }

  // ── Notifications turned off for the app (in Android settings): one tap opens the page, and the app comes back by itself once allowed ──
  var BLOCK_KEY = 'ayuAndroidBlockedLater';
  function wantsNotifications(){
    try{ return !!((typeof isMasterNotifyOn === 'function' && isMasterNotifyOn()) || (typeof routineNotificationsEnabled === 'function' && routineNotificationsEnabled()) || alarmList().length); }catch(e){ return false; }
  }
  function showBlockedCard(){
    var card = document.getElementById('ayu-blocked-card');
    if(perm !== 'denied' && ls(BLOCK_KEY)) ls(BLOCK_KEY, '');   // allowed again: a later block asks again
    var want = perm === 'denied' && wantsNotifications() && cfgOn('asks.notifications', true) && !ls(BLOCK_KEY) && document.body;   // "Later" is final
    if(!want){ if(card) card.remove(); return; }
    if(card) return;
    var ex = document.getElementById('ayu-exact-card'); if(ex) ex.remove();
    permSheet('ayu-blocked-card', 'Notifications are off', 'Notifications are off', 'Turn on notifications to get your reminders.', 'Open settings',
      function(){ P.openNotificationSettings().catch(noop); }, function(){ ls(BLOCK_KEY, 'done'); });
  }
  // Allowed in Android settings: the phone brings the app back and tells us; refresh everything at once.
  try{ P.addListener('permissionsChanged', function(){ refreshStatus().then(function(){ sync(true); }); }); }catch(e){}

  // ── "Alarms & reminders" permission: without it Android may deliver reminders some minutes late ──
  // Asking for a permission: only when it was on before and is off now (an update can turn it off), or never asked yet.
  // "Later" on its card is final. Turning the permission on starts it fresh, so a later reset asks again.
  // the switch panel (config/app-config.json, read by the page): missing or no copy yet = the built-in value
  function cfgOn(path, def){ try{ return window.ayuCfg ? window.ayuCfg.on(path, def) : def; }catch(e){ return def; } }
  function cfgNum(path, def, min, max){ try{ return window.ayuCfg ? window.ayuCfg.num(path, def, min, max) : def; }catch(e){ return def; } }
  function permAsk(name, on, active){
    if(!on && !cfgOn('asks.' + ({ exact:'exactAlarms', fs:'fullScreenAlarms', battery:'battery', notif:'notifications' }[name] || name), true)) return false;   // switched off in the config file
    var AK = 'ayuAsk_' + name, LK = 'ayuLast_' + name, ask = ls(AK), last = ls(LK);
    if(on){ if(ask) ls(AK, ''); ls(LK, 'on'); return false; }
    if(!active) return false;                   // no alarm or reminder set: nothing to ask for
    if(ask === 'done') return false;            // "Later" was tapped: that is the answer
    if(ask === 'open') return true;             // asked already and not answered: keep asking until Later or allowed
    if(last === 'off'){ ls(AK, 'done'); return false; }   // it was off already before (the person's choice): not asked
    ls(AK, 'open'); ls(LK, 'off'); return true; // it was on, or never seen: ask now
  }
  // ── "Alarms & reminders" permission: without it Android may deliver reminders some minutes late ──
  // The permission pop-ups share one design: the section-coloured sheet with hills (same as "Full-screen alarms are off")
  function permSheet(id, label, title, text, goText, onGo, onLater){
    if(document.getElementById('ayu-setup')) return null;   // the one-time set-up sheet is open: it asks for these; they are asked later if still needed
    dlgCss();
    var b = document.createElement('div'); b.className = 'ayu-upd-dlg ayu-fs-dlg'; b.id = id; b.setAttribute('role', 'dialog'); b.setAttribute('aria-modal', 'true'); b.setAttribute('aria-label', label);
    b.innerHTML = '<div class="ud-card"><div class="ud-grab"></div><div class="ud-head"><div class="ud-ic"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 22a2 2 0 0 0 2-2h-4a2 2 0 0 0 2 2zM18 16v-5a6 6 0 0 0-12 0v5l-2 2h16z"/></svg></div><div><b class="ud-t">' + title + '</b>'
      + '<p class="ud-p">' + text + '</p></div></div>'
      + '<div class="ud-btns"><button type="button" class="ud-later">Later</button><button type="button" class="ud-go">' + goText + '</button></div>'
      + '<svg class="ud-hills" viewBox="0 0 391 70" preserveAspectRatio="none" aria-hidden="true"><path d="M0 40Q90 10 190 38T391 26V70H0Z" fill="currentColor" opacity=".22"/><path d="M0 52Q110 28 220 52T391 44V70H0Z" fill="currentColor" opacity=".42"/><path d="M0 62Q120 46 250 62T391 58V70H0Z" fill="currentColor" opacity=".85"/></svg></div>';
    b.querySelector('.ud-later').addEventListener('click', function(){ onLater(); b.remove(); });
    b.querySelector('.ud-go').addEventListener('click', onGo);
    document.body.appendChild(b);
    return b;
  }
  var CARD_KEY = 'ayuAndroidExactLater';
  function showExactCard(){
    var card = document.getElementById('ayu-exact-card');
    if(ls(CARD_KEY) && !ls('ayuAsk_exact')){ ls('ayuAsk_exact', 'done'); }   // a "Later" from an older version counts as the answer
    var want = permAsk('exact', state.exact, state.active) && document.body && !document.getElementById('ayu-blocked-card');
    if(!want){ if(card) card.remove(); return; }
    if(card) return;
    permSheet('ayu-exact-card', 'Allow exact reminders', 'Reminders on time', 'Allow “Alarms &amp; reminders” so reminders ring on the exact minute.', 'Allow',
      function(){ P.openExactAlarmSettings().catch(noop); }, function(){ ls('ayuAsk_exact', 'done'); });
  }
  // ── Battery: "Unrestricted" keeps reminders on time on phones with strict battery savers. Asked once, after a reminder is on ──
  function showBatteryCard(){
    var card = document.getElementById('ayu-battery-card');
    if(typeof state.battery !== 'boolean' || !document.body) return;
    if(state.battery){ ls('ayuLast_battery', 'on'); if(card) card.remove(); return; }
    if(card) return;
    if(document.querySelector('.ayu-upd-dlg')) return;   // one pop-up at a time; asked on a later check
    if(!permAsk('battery', false, state.active)) return;
    permSheet('ayu-battery-card', 'Keep reminders on time', 'Keep reminders on time', 'Let AyuBase6 run in the background.', 'Allow',
      function(){ ls('ayuAsk_battery', 'done'); var c = document.getElementById('ayu-battery-card'); if(c) c.remove(); state.openAppSettings(); },
      function(){ ls('ayuAsk_battery', 'done'); });
  }
  function addStyle(){
    var st = document.createElement('style'); st.id = 'ayu-android-bridge-css';
    st.textContent = '#ayu-exact-card,.ayu-card{position:fixed;left:12px;right:12px;bottom:calc(12px + env(safe-area-inset-bottom,0px));z-index:2147483000;max-width:520px;margin:0 auto;'
      + 'background:#fff;color:#2d2b23;border-radius:14px;box-shadow:0 8px 28px rgba(0,0,0,.22);padding:12px 14px;display:flex;flex-direction:column;gap:10px;font:inherit;font-size:.86rem;line-height:1.45;'
      + 'border-left:5px solid var(--footer-accent,#6f9a1c)}'
      + '#ayu-exact-card .ayu-ec-text,.ayu-card .ayu-ec-text{display:flex;flex-direction:column;gap:2px}'
      + '#ayu-exact-card .ayu-ec-btns,.ayu-card .ayu-ec-btns{display:flex;justify-content:flex-end;gap:8px}'
      + '#ayu-exact-card button,.ayu-card button{border:0;border-radius:10px;padding:8px 16px;font:inherit;font-weight:600;cursor:pointer}'
      + '#ayu-exact-card .ayu-ec-allow,.ayu-card .ayu-ec-allow{background:var(--footer-accent,#6f9a1c);color:#fff}'
      + '#ayu-exact-card .ayu-ec-later,.ayu-card .ayu-ec-later{background:transparent;color:var(--footer-accent,#6f9a1c)}'
      // × at the top right closes a card (the same as "Later" before)
      + '#ayu-exact-card .ayu-ec-x,.ayu-card .ayu-ec-x{position:absolute;top:4px;right:6px;padding:2px 8px;border-radius:8px;font-size:22px;line-height:1;font-weight:400;color:#5b5847}'
      + '#ayu-exact-card .ayu-ec-text,.ayu-card .ayu-ec-text{padding-right:26px}'
      + '#ayu-toast{position:fixed;left:50%;transform:translateX(-50%);bottom:calc(20px + env(safe-area-inset-bottom,0px));z-index:2147483001;background:#2d2b23;color:#fff;border-radius:12px;padding:10px 16px;font:inherit;font-size:.86rem;max-width:86vw;box-shadow:0 6px 18px rgba(0,0,0,.25)}'
      // the app is installed already: no install buttons or install tips
      + '#install-app-btn,#routines-install-app-btn,#install-help,#routines-install-help{display:none!important}';
    document.head.appendChild(st);
  }

  // ── A new app version: the website's config/android-app.json names it. Backup & Restore → App Updates checks it when the person presses "Check for update"; a quiet check also runs when the app opens (every 4 hours at most) and only lights the dot. ──

  var upd = state.update = { mine:null, latest:null, checkedAt:0, error:'', phase:'', pct:0 };
  function updEvent(){ try{ window.dispatchEvent(new Event('ayu-update-info')); }catch(e){} }
  // Which version this is: "website" (updates itself from ayubase6.com) or "play" (Google Play updates it)
  var PLAY_URL = 'https://play.google.com/store/apps/details?id=com.ayubase6.app';
  // The screens carry the number of the app version they were packed in. If the app is newer than its screens,
  // the web view is showing kept copies of old ones: they are dropped and the page is loaded again (twice at most).
  function screensCheck(st){
    try{
      var www = +window.AYU_WWW_VERSION || 0, app = +(st && st.versionCode) || 0;
      state.wwwVersion = www;
      if(!www || !app || www === app) return;
      var n = +(sessionStorage.getItem('ayuFreshTry') || 0);
      if(n < 2 && typeof P.reloadFresh === 'function'){ sessionStorage.setItem('ayuFreshTry', String(n + 1)); P.reloadFresh().catch(noop); }
    }catch(e){}
  }
  var storeP = P.getStatus().then(function(st){ if(st && st.versionCode){ window.AYU_APP_CODE = Number(st.versionCode) || 0; window.AYU_APP_NAME = String(st.versionName || ''); window.AYU_APP_TIME = Number(st.installedAt) || 0; window.AYU_DEVICE_MODEL = (function(){ var m = String(st.deviceModel || '').trim(), br = String(st.deviceBrand || '').trim(); if(!br || !m) return m || br; if(br === br.toLowerCase()) br = br.charAt(0).toUpperCase() + br.slice(1); return m.toLowerCase().indexOf(br.toLowerCase()) === 0 ? m : br + ' ' + m; })(); window.AYU_OS = String(st.osVersion || ''); } screensCheck(st); if(st && !upd.mine && st.versionName){ upd.mine = { code:Number(st.versionCode) || 0, name:String(st.versionName || '') }; updEvent(); }   /* the Google Play version shows its number too */ if(st && st.selfInstall === false){ state.selfInstall = false; upd.viaBrowser = true; } return String((st && st.store) || 'website'); }, function(){ return 'website'; })
    .then(function(s){ state.store = upd.store = s; if(s === 'play'){ upd.latest = null; updEvent(); } return s; });
  function fetchWithin(url, ms){
    var ctl = (typeof AbortController === 'function') ? new AbortController() : null, t = setTimeout(function(){ try{ if(ctl) ctl.abort(); }catch(e){} }, ms);
    return fetch(url, ctl ? { cache:'no-store', signal:ctl.signal } : { cache:'no-store' }).then(function(r){ clearTimeout(t); return r; }, function(e){ clearTimeout(t); throw e; });
  }
  state.updateCheck = function(loud){
    if(state.store === 'play') return playCheck(true, !!loud);   // Google Play (in-app update); never the Play Store page
    upd.error = ''; upd.phase = upd.phase === 'downloading' ? upd.phase : 'checking'; updEvent();
    return Promise.all([
      P.getStatus().catch(function(){ return {}; }),
      fetchWithin('config/android-app.json?t=' + Date.now(), 8000)   // the query skips the website's 10-minute cache; a stuck request gives up after 8 s and is tried again
     .then(function(r){ if(!r.ok) throw new Error('http'); return r.json(); })
    ]).then(function(v){
      upd.mine = { code:Number(v[0] && v[0].versionCode) || 0, name:String((v[0] && v[0].versionName) || '') };
      var cfg = v[1];
      upd.latest = (cfg && Number(cfg.versionCode) > upd.mine.code && /^https:\/\//.test(String(cfg.url || ''))) ? cfg : null;
      upd.checkedAt = Date.now(); if(upd.phase === 'checking') upd.phase = '';
      updEvent(); return upd;
    }, function(){
      if(!upd.mine) P.getStatus().then(function(st){ upd.mine = { code:Number(st.versionCode) || 0, name:String(st.versionName || '') }; updEvent(); }).catch(noop);
      upd.error = navigator.onLine === false ? 'offline' : 'failed'; if(upd.phase === 'checking') upd.phase = ''; updEvent(); return upd;
    });
  };
  // A quiet check when the app opens or comes to the front, at most once every 4 hours (website/GitHub version only).
  // It only lights the dot on the Info icon (and in Backup & Restore → App Updates); there is no pop-up and no banner.
  var AUTO_KEY = 'ayuUpdAutoAt', AUTO_MS = 4 * 3600 * 1000, autoBusy = false;
  function autoCheck(){
    try{
      if(state.store !== 'website' || autoBusy || upd.phase) return;
      var last = +(localStorage.getItem(AUTO_KEY) || 0);
      if(last && Date.now() - last < AUTO_MS && Date.now() >= last) return;
      autoBusy = true;
      Promise.all([ P.getStatus().catch(function(){ return {}; }), fetchWithin('config/android-app.json?t=' + Date.now(), 8000).then(function(r){ if(!r.ok) throw new Error('http'); return r.json(); }) ])
        .then(function(v){
          try{ localStorage.setItem(AUTO_KEY, String(Date.now())); }catch(e){}
          var mine = Number(v[0] && v[0].versionCode) || 0, cfg = v[1];
          if(!upd.mine) upd.mine = { code:mine, name:String((v[0] && v[0].versionName) || '') };
          if(cfg && Number(cfg.versionCode) > mine && /^https:\/\//.test(String(cfg.url || ''))){ upd.latest = cfg; upd.checkedAt = Date.now(); updEvent(); }
        })
        .catch(noop)
        .then(function(){ autoBusy = false; });
    }catch(e){ autoBusy = false; }
  }
  storeP.then(function(){ setTimeout(autoCheck, 1500); });
  document.addEventListener('visibilitychange', function(){ if(!document.hidden) setTimeout(autoCheck, 800); });
  // Update: download (progress), then Android's install screen. If installing updates is not allowed yet, Android's
  // switch opens; coming back to the app continues by itself.
  var waitAllow = false;
  function openInstaller(){
    return P.updateInstall().then(function(r){
      if(r && r.needAllow){ waitAllow = true; upd.phase = 'allow'; updEvent(); return; }
      upd.phase = 'installing'; updEvent();
    }, function(){ upd.phase = ''; upd.error = 'install'; updEvent(); });
  }
  state.updateInstall = function(){ return openInstaller(); };
  // Update was tapped: ask the site once more for the newest version first (a newer one may have come out since the last check),
  // then download that one. If the site cannot be reached, the version found earlier is used.
  var starting = false;
  state.updateStart = function(){
    if(state.store === 'play') return playStart();
    if(!upd.latest || upd.phase === 'downloading' || starting) return Promise.resolve();
    starting = true;
    return fetchWithin('config/android-app.json?t=' + Date.now(), 4000)
      .then(function(r){ return r.ok ? r.json() : null; })
      .then(function(cfg){
        var mine = (upd.mine && upd.mine.code) || 0;
        if(cfg && Number(cfg.versionCode) > mine && /^https:\/\//.test(String(cfg.url || ''))){ upd.latest = cfg; updEvent(); }
      }).catch(noop)
      .then(function(){ starting = false; return startNow(); });
  };
  function startNow(){
    if(state.store === 'play') return playStart();   // Google Play installs the updates (in-app)
    var cfg = upd.latest; if(!cfg) return Promise.resolve();
    if(state.selfInstall === false || typeof P.updateDownload !== 'function'){   // no installer in the app: the browser downloads it, the person opens the file
      P.openUrl({ url:String(cfg.url) }).catch(noop); upd.phase = ''; upd.browserAt = Date.now(); updEvent(); return Promise.resolve();
    }
    if(upd.phase === 'downloading') return Promise.resolve();
    upd.phase = 'downloading'; upd.pct = 0; upd.error = ''; updEvent();
    return P.updateDownload({ url:String(cfg.url) }).then(function(){
      upd.pct = 100;
      // Finished while the person was in another app: Android shows "Update downloaded · Tap to install";
      // the install screen opens when the app is on screen again.
      if(document.hidden){ installOnReturn = true; upd.phase = ''; updEvent(); return; }
      return openInstaller();
    }, function(e){
      upd.phase = ''; upd.error = /cancel/i.test(String(e && e.message || e)) ? '' : 'download'; updEvent();
    });
  }
  ;
  // × on the progress bar: stop the download (the part already downloaded is deleted)
  var installOnReturn = false;
  storeP.then(function(){ if(state.selfInstall !== false && typeof P.updateCancel === 'function') state.updateCancel = function(){ return P.updateCancel().catch(noop); }; });
  try{ P.addListener('updateProgress', function(d){ upd.pct = Math.max(0, Math.min(100, +(d && d.pct) || 0)); updEvent(); }); }catch(e){}
  document.addEventListener('visibilitychange', function(){
    if(document.hidden) return;
    if(installOnReturn){ installOnReturn = false; setTimeout(openInstaller, 300); }
    if(waitAllow && state.selfInstall !== false && typeof P.updateCanInstall === 'function'){
      P.updateCanInstall().then(function(r){ if(r && r.allowed && r.ready){ waitAllow = false; openInstaller(); } }).catch(noop);
    }
    if(upd.phase === 'installing'){ upd.phase = ''; updEvent(); }   // back from Android's screen without updating
  });


  // ── Google Play version: in-app update (flexible). The page asks Google Play (not the website, not Firebase) when the app opens or
  // comes to the front, at most every 6 hours. A banner at the foot of every tab (in the tab's colour) offers Update; Google Play
  // downloads it while the app keeps working; then Install & restart. The × hides the banner for 7 days (a newer version shows it again at once). ──
  var PU = (typeof C.registerPlugin === 'function') ? C.registerPlugin('AyuPlayUpdate') : (C.Plugins && C.Plugins.AyuPlayUpdate);
  var pNote = false, pTry = 0, pAuto = false, PK = 'ayuPlayUpd', PHIDE = 'ayuPlayUpdHide', PGAP = 6 * 3600 * 1000, PHIDE_MS = 7 * 86400 * 1000, pbarClosed = false, pBusy = false;
  function pGet(k){ try{ return JSON.parse(localStorage.getItem(k) || 'null'); }catch(e){ return null; } }
  function pSet(k, v){ try{ localStorage.setItem(k, JSON.stringify(v)); }catch(e){} }
  function pHidden(code){ var h = pGet(PHIDE); return !!(h && code <= h.code && Date.now() >= h.at && Date.now() - h.at < cfgNum('updates.hideDays', 7, 1, 30) * 86400 * 1000); }
  function playCheck(manual, loud){
    if(!PU || typeof PU.check !== 'function'){ if(manual){ upd.error = 'failed'; upd.checkedAt = Date.now(); updEvent(); } return Promise.resolve(upd); }
    if(pBusy) return Promise.resolve(upd);
    pBusy = true; upd.error = '';
    var t0 = Date.now();
    if(loud && !upd.phase){ upd.phase = 'checking'; updEvent(); }
    return PU.check().then(function(r){
      var wait = loud ? Math.max(0, 700 - (Date.now() - t0)) : 0;
      return new Promise(function(ok){ setTimeout(function(){ ok(r); }, wait); });
    }).then(function(r){
      pBusy = false; upd.checkedAt = Date.now();
      try{ window.AYU_PLAY_DIAG = { ok: !!(r && r.ok !== false), ua: r && r.ua, flex: !!(r && r.flex), avail: !!(r && r.available), code: Number(r && r.code) || 0, err: String((r && r.err) || '').split(':')[0].slice(0, 40) }; }catch(e){}   // for the admin Google Play box
      if(!r || r.ok === false){ upd.error = navigator.onLine === false ? 'offline' : 'failed'; if(upd.phase === 'checking') upd.phase = ''; if(!manual){ upd.error = ''; if(pTry < 3){ pTry++; setTimeout(function(){ playCheck(false, false); }, [4000, 15000, 45000][pTry - 1]); } } }
      else if(pStarting){ updEvent(); }   // Google's window is open: leave the screen as it is
      else {
        pTry = 0;
        upd.latest = r.available ? { versionCode:Number(r.code) || 0 } : null;
        upd.phase = r.downloaded ? 'ready' : (r.downloading ? 'downloading' : '');
        if(r.downloaded) pbarClosed = false;
        pSet(PK, { at:Date.now(), code:upd.latest ? upd.latest.versionCode : 0 });
        try{ localStorage.setItem(AUTO_KEY, String(Date.now())); }catch(e){}
      }
      updEvent(); return upd;
    }, function(){ pBusy = false; if(upd.phase === 'checking') upd.phase = ''; if(manual) upd.error = 'failed'; updEvent(); return upd; });
  }
  function playAuto(onOpen){
    if(state.store !== 'play') return;
    // Google Play is asked every time the app opens and every time the person comes back to it (a call to the Play app on the phone,
    // nothing on the website, GitHub or Firebase), and every 5 minutes while the app is on screen (see the timer below).
    // A remembered update stays on screen meanwhile; the answer then confirms it, replaces it with a newer one, or clears it.
    playCheck(false, false);
  }
  setInterval(function(){   // only while the app is on screen; once an update is found there is nothing new to learn, unless it is downloading
    if(document.hidden || state.store !== 'play') return;
    if(upd.latest && !upd.phase) return;
    playCheck(false, false);
  }, 5 * 60 * 1000);
  // Must-update (config file): builds older than updates.requiredCode get the bar without the X, until updates.requiredUntil (if given)
  function pReq(){
    var code = cfgNum('updates.requiredCode', 0, 0, 999999), mine = upd.mine && upd.mine.code;
    if(!(code > 0) || !mine || mine >= code) return null;
    var until = '';
    try{ until = String(window.ayuCfg.get('updates.requiredUntil', '') || ''); }catch(e){}
    var m = /^\s*(\d{1,2})-([A-Za-z]{3})-(\d{4})\s*$/.exec(until);
    if(m){ var mo = 'jan feb mar apr may jun jul aug sep oct nov dec'.indexOf(m[2].toLowerCase()) / 4, end = new Date(+m[3], mo, +m[1], 23, 59, 59);
      if(mo === (mo | 0) && mo >= 0 && Date.now() > end.getTime()) return null; }
    var tx = ''; try{ tx = String(window.ayuCfg.get('updates.requiredText', '') || '').trim().slice(0, 40); }catch(e){}
    return { text: tx || 'Update required' };
  }
  var pStarting = false;
  function playStart(){
    if(!PU || typeof PU.start !== 'function') return Promise.resolve();
    if(upd.phase === 'ready') return playRestart();
    if(upd.phase === 'downloading' || pStarting) return Promise.resolve();
    // The progress starts only after the person taps Update in Google Play's own window (start() answers then); "No thanks" leaves the banner as it was
    pStarting = true; upd.error = ''; pbarClosed = false; pAuto = true;   // one tap: it restarts by itself when the download ends
    return PU.start().then(function(){ pStarting = false; if(!upd.phase){ upd.phase = 'downloading'; upd.pct = 0; } updEvent(); }, function(){ pStarting = false; });
  }
  var pRestartOnShow = false;
  function pRestartSoon(){
    setTimeout(playRestart, 3200);   // long enough to see the bar fill to 100% and a short hold before "Installing"
    setTimeout(function(){ if(upd.phase === 'downloading' && upd.pct === 100){ upd.phase = 'ready'; updEvent(); } }, 8000);   // still here after 8 s: offer the button
  }
  function playRestart(){ if(!PU || typeof PU.complete !== 'function') return Promise.resolve(); return PU.complete().catch(noop); }
  state.updateRestart = playRestart;
  storeP.then(function(s){
    if(s !== 'play') return;
    var k = pGet(PK);   // the last answer is kept until the app is updated, so every start shows the banner, the Info dot and the Update button at once
    if(k && k.code && upd.mine && k.code > upd.mine.code){ upd.latest = { versionCode:k.code }; upd.checkedAt = k.at; }
    else if(k && k.at) upd.checkedAt = k.at;
    updEvent();
    var cur = upd.mine && upd.mine.code, seen = +(ls('ayuSeenVer') || 0);   // first open on a newer version: a short "App updated" note
    if(cur){ if(seen && cur > seen){ pNote = true; setTimeout(function(){ pNote = false; barPaint(); }, 4000); barPaint(); } ls('ayuSeenVer', String(cur)); }
    try{ if(PU) PU.addListener('playUpdate', function(d){
      var st = d && d.status;
      if(st === 'downloading'){ if(pStarting) return;   // Google's own window is still open: no bar yet (it starts when the person taps Update there)
        upd.phase = 'downloading'; upd.pct = Math.max(0, Math.min(100, +(d.pct) || 0)); }
      else if(st === 'downloaded'){ pbarClosed = false;
        if(pAuto){ pAuto = false; upd.phase = 'downloading'; upd.pct = 100;   // the bar stays full (no "Install & restart" flash) until Google restarts the app
          if(document.hidden) pRestartOnShow = true;   // Google's window is still in front: restart as soon as the app is back on screen
          else pRestartSoon(); }
        else { pAuto = false; upd.phase = 'ready'; }   // the person did not start it in this session: the one button ("Update & restart") finishes it
      }
      else if(st === 'failed' || st === 'canceled'){ upd.phase = ''; pAuto = false; }
      updEvent();
    }); }catch(e){}
    setTimeout(function(){ playAuto(true); }, 1500);
  });
  document.addEventListener('visibilitychange', function(){
    if(!document.hidden && pRestartOnShow){ pRestartOnShow = false; pRestartSoon(); return; }
    if(!document.hidden && state.store === 'play') setTimeout(function(){ playAuto(); }, 800);
  });
  // The banner
  // The number shown climbs steadily to what Google reports (a small update can jump from a few % to done in one step), so the bar is seen to fill before "Installing"
  var dShown = 0, dTimer = 0, dFullAt = 0;   // dFullAt: when the bar reached 100% (it is shown full for a moment before "Installing")
  function dispPct(){
    var t = Math.max(0, Math.min(100, upd.pct || 0));
    if(upd.phase !== 'downloading'){ dShown = 0; dFullAt = 0; return t; }
    if(dShown > t) dShown = t;
    if(dShown < t && !dTimer){
      dTimer = setInterval(function(){
        var tt = Math.max(0, Math.min(100, upd.pct || 0));
        if(upd.phase !== 'downloading' || dShown >= tt){ clearInterval(dTimer); dTimer = 0; barPaint(); return; }
        dShown = Math.min(tt, dShown + (tt - dShown > 30 ? 3 : 2));
        if(dShown >= 100 && !dFullAt){ dFullAt = Date.now(); setTimeout(barPaint, 650); }
        barPaint();
      }, 60);
    }
    if(dShown >= 100 && !dFullAt){ dFullAt = Date.now(); setTimeout(barPaint, 650); }
    return dShown;
  }
  function dInstalling(){ return dShown >= 100 && dFullAt && Date.now() - dFullAt >= 600; }
  var bar = null;
  function barBuild(){
    if(bar) return bar;
    if(!document.getElementById('ayu-ub-css')){
      var cs = document.createElement('style'); cs.id = 'ayu-ub-css';
      var SC = 'var(--ayu-sab,env(safe-area-inset-bottom,0px))';   // the gap under the strip (gesture area, none with the 3-button bar): filled with scenery
      cs.textContent = '#ayu-upd-bar{position:fixed;left:0;right:0;bottom:0;z-index:2147482000;display:none;flex-direction:column;box-sizing:border-box;width:100%;background:linear-gradient(180deg,#3bb6ae,color-mix(in srgb,var(--footer-accent,#1d9a94) 92%,#000));color:#fff;font:inherit;font-size:13px;font-weight:800;line-height:1;box-shadow:inset 0 1px 0 rgba(255,255,255,.45),0 -4px 16px color-mix(in srgb,var(--footer-accent,#1a86b5) 60%,transparent)}'
        + '#ayu-upd-bar.on{display:flex}'
        + '#ayu-upd-bar .ub-row{position:relative;display:flex;align-items:center;gap:7px;min-height:calc(34px + min(' + SC + ',14px));padding:1px 12px 11px;box-sizing:border-box}'
        + '#ayu-upd-bar .ub-hl{position:absolute;left:0;bottom:0;width:100%;height:18px;pointer-events:none;display:block}'
        + '#ayu-upd-bar .ub-ic{flex:none;display:flex;position:relative}#ayu-upd-bar .ub-ic svg{width:20px;height:20px}'
        + '#ayu-upd-bar .ub-tx{flex:0 0 auto;min-width:7.2em;position:relative;font-size:11.5px;font-weight:800;line-height:1.15;text-align:left}#ayu-upd-bar .ub-t{display:block;white-space:nowrap}#ayu-upd-bar .ub-t span{display:block}'
        + '#ayu-upd-bar .ub-pb{flex:1;min-width:0;display:flex;align-items:center;gap:9px}#ayu-upd-bar .ub-pb[hidden]{display:none}#ayu-upd-bar .ub-tr{position:relative;flex:1;min-width:0;height:5px;border-radius:3px;background:rgba(255,255,255,.3);overflow:hidden}#ayu-upd-bar .ub-tr i{display:block;height:100%;width:0;background:#fff;border-radius:3px;transition:width .3s}'
        + '#ayu-upd-bar .ub-tr.ind i{width:35%!important;animation:ubm 1s infinite alternate linear}@keyframes ubm{from{margin-left:0}to{margin-left:65%}}'
        + '#ayu-upd-bar .ub-pc{flex:none;min-width:2.6em;text-align:right;font-size:12.5px;font-weight:800;line-height:1;color:#fff}'
        + '#ayu-upd-bar .ub-go{position:relative;top:0;margin:0 26px 0 auto;border:0;border-radius:7px;padding:5px 11px;font:inherit;font-size:11px;font-weight:800;white-space:nowrap;background:#fff;color:color-mix(in srgb,var(--footer-accent,#1a86b5) 78%,#000);box-shadow:0 2px 8px rgba(0,0,0,.25);cursor:pointer}#ayu-upd-bar .ub-go[hidden]{display:none}'
        + '#ayu-upd-bar .ub-x{position:absolute;top:-1px;right:0;border:0;background:none;padding:4px;display:flex;color:#fff;opacity:.9;cursor:pointer}#ayu-upd-bar .ub-x svg{width:13px;height:13px}#ayu-upd-bar .ub-sc svg path:nth-of-type(1){fill:rgba(255,255,255,.16)!important}#ayu-upd-bar .ub-sc svg path:nth-of-type(2){fill:rgba(255,255,255,.26)!important}#ayu-upd-bar .ub-sc svg g{fill:rgba(255,255,255,.55)!important}'
        + '#ayu-upd-bar .ub-sc{display:block;position:absolute;left:-1px;bottom:3px;width:calc(100% + 2px);margin:0;height:calc(min(' + SC + ',14px) + 1px);overflow:hidden;pointer-events:none}#ayu-upd-bar.hs .ub-hl{display:none}#ayu-upd-bar .ub-sc svg{position:absolute;left:0;bottom:0;width:100%;height:100%;display:block}'
        + 'html.ayu-has-upd-bar body{padding-bottom:calc(46px + ' + SC + ')!important}'
        + 'html.ayu-has-upd-bar #ayu-toast{bottom:calc(56px + ' + SC + ')}'
        + 'html.ayu-tp-bottom #ayu-upd-bar{bottom:var(--ayu-bn,0px)}html.ayu-tp-bottom #ayu-upd-bar .ub-sc{display:none}'
        + 'html.ayu-tp-bottom.ayu-has-upd-bar body{padding-bottom:calc(var(--ayu-bn,0px) + 48px)!important}html.ayu-tp-bottom.ayu-has-upd-bar #ayu-toast{bottom:calc(var(--ayu-bn,0px) + 60px)}'
        + 'html.ayu-has-upd-bar body #ayu-pfc:not(#ub1):not(#ub2):not(#ub3):not(#ub4):not(#ub5):not(#ub6):not(#ub7):not(#ub8):not(#ub9):not(#ub10):not(#ub11):not(#ub12):not(#ub13):not(#ub14):not(#ub15):not(#ub16):not(#ub17):not(#ub18):not(#ub19):not(#ub20):not(#ub21):not(#ub22):not(#ub23):not(#ub24):not(#ub25):not(#ub26):not(#ub27):not(#ub28):not(#ub29):not(#ub30){bottom:calc(var(--ayu-ub,0px) + 8px)!important}'   // the Info / Settings panel ends above the strip, so its last lines can be reached
        + 'html.ayu-has-upd-bar.ayu-fp2 body .app-footer:not(#ub1):not(#ub2):not(#ub3):not(#ub4):not(#ub5):not(#ub6):not(#ub7):not(#ub8):not(#ub9):not(#ub10):not(#ub11):not(#ub12):not(#ub13):not(#ub14):not(#ub15){height:var(--fp2-h,500px)!important;max-height:var(--fp2-h,500px)!important}'   // the panel is measured from the card, which already sits above the strip, so the scrolling area ends exactly at the card bottom (no empty band above the strip)
        + '';
      document.head.appendChild(cs);
    }
    bar = document.createElement('div'); bar.id = 'ayu-upd-bar'; bar.setAttribute('role', 'status');
    bar.innerHTML = '<div class="ub-row"><svg class="ub-hl" viewBox="0 0 390 18" preserveAspectRatio="none" aria-hidden="true"><path d="M0 9 C40 2 80 2 120 8 S200 14 250 7 S340 1 390 8 V18 H0Z" fill="#fff" fill-opacity=".14"/><path d="M0 13 C50 8 100 8 150 13 S250 16 300 11 S360 8 390 12 V18 H0Z" fill="#fff" fill-opacity=".2"/></svg>'
      + '<span class="ub-ic"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"><path d="M12 3v12M7 11l5 5 5-5M5 20h14"/></svg></span>'
      + '<span class="ub-tx"><span class="ub-t"></span></span>'
      + '<div class="ub-pb" hidden><span class="ub-tr"><i></i></span><b class="ub-pc"></b></div>'
      + '<button type="button" class="ub-go"></button>'
      + '<button type="button" class="ub-x" aria-label="Close"><svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round"><path d="M6 6l12 12M18 6L6 18"/></svg></button></div>'
      // the gap under the strip (where the phone's gesture line sits): small hills, trees and stars
      + '<div class="ub-sc"><svg viewBox="0 0 390 26" preserveAspectRatio="none" aria-hidden="true"><path d="M0 14 C40 4 80 4 120 12 S200 20 250 10 S340 2 390 12 V26 H0Z" style="fill:color-mix(in srgb,var(--footer-accent,#1a86b5) 50%,#fff)"/><path d="M0 20 C50 12 100 12 150 19 S250 24 300 17 S360 12 390 18 V26 H0Z" style="fill:color-mix(in srgb,var(--footer-accent,#1a86b5) 68%,#fff)"/><g style="fill:color-mix(in srgb,var(--footer-accent,#1a86b5) 88%,#fff)"><path d="M300 17l4-9 4 9z"/><path d="M309 18l3.5-8 3.5 8z"/><path d="M60 19l3.5-8 3.5 8z"/></g><circle cx="338" cy="7" r="2" style="fill:color-mix(in srgb,var(--footer-accent,#1a86b5) 70%,#fff)"/><circle cx="90" cy="6" r="1.4" style="fill:color-mix(in srgb,var(--footer-accent,#1a86b5) 60%,#fff)"/><circle cx="200" cy="5" r="1.2" style="fill:color-mix(in srgb,var(--footer-accent,#1a86b5) 55%,#fff)"/></svg></div>';
    document.body.appendChild(bar);
    bar.querySelector('.ub-go').addEventListener('click', function(){ if(upd.phase === 'ready') playRestart(); else playStart(); });
    bar.querySelector('.ub-x').addEventListener('click', function(){
      if(upd.phase === 'downloading' || upd.phase === 'ready') pbarClosed = true;   // downloading: hidden until it is ready; ready: hidden until the app opens again
      else if(upd.latest) pSet(PHIDE, { code:upd.latest.versionCode || 0, at:Date.now() });   // 7 days, or until a newer version
      barPaint();
    });
    var kb = function(e){ var el = e.target, t = el && el.tagName; if(t === 'TEXTAREA' || (t === 'INPUT' && !/^(checkbox|radio|range|button|submit|reset|file|color)$/i.test(el.type || ''))) document.documentElement.classList.toggle('ayu-kbd', e.type === 'focusin'); };   // only a field that opens the keyboard hides the bar: a drop-down or a switch does not
    document.addEventListener('focusin', kb); document.addEventListener('focusout', kb);
    return bar;
  }
  function barPaint(){
    if(state.store !== 'play' || !document.body) return;
    var mode = '', req = pReq();
    var sa = document.getElementById('sec-appupd') || document.getElementById('sec-app'), onAU = !!(sa && sa.getClientRects().length && getComputedStyle(sa).display !== 'none');   // Info → App Update shows the same Update button: no banner there
    var subOn = !!(window.ayuSubBarOn && window.ayuSubBarOn());   // the subscription banner is showing: it takes the place of this one
    if(subOn) mode = '';
    else if(pNote) mode = 'note';   // "App updated": the first open on a newer version, for a few seconds
    else if(onAU) mode = '';
    else if(upd.phase === 'ready' && (!pbarClosed || req)) mode = 'ready';
    else if(upd.phase === 'downloading' && (!pbarClosed || req)) mode = 'dl';
    else if(!upd.phase && upd.latest && (req || (cfgOn('updates.banner', true) && !pHidden(upd.latest.versionCode || 0)))) mode = 'new';
    if(!mode && !bar) return;
    var b = barBuild(), on = !!mode;
    b.classList.toggle('on', on); document.documentElement.classList.toggle('ayu-has-upd-bar', on);
    try{ var scn = b.querySelector('.ub-sc'); b.classList.toggle('hs', !!(scn && scn.offsetHeight > 3)); }catch(e){}   // the scenery strip under the row is showing: the row's own hills would double it
    try{   // the bottom gap under the bar is measured only while the keyboard is closed and kept while it is open, so the bar keeps its size and nothing below it jumps
      if(!document.documentElement.classList.contains('ayu-kbd')){
        var pr = document.getElementById('ayu-sab-probe');
        if(!pr){ pr = document.createElement('div'); pr.id = 'ayu-sab-probe'; pr.style.cssText = 'position:fixed;left:0;bottom:0;width:1px;height:env(safe-area-inset-bottom,0px);visibility:hidden;pointer-events:none'; document.body.appendChild(pr); }
        document.documentElement.style.setProperty('--ayu-sab', pr.offsetHeight + 'px');
      }
      document.documentElement.style.setProperty('--ayu-ub', on ? b.offsetHeight + 'px' : '0px');
    }catch(e){}
    if(!on) return;
    var t = b.querySelector('.ub-t'), pb = b.querySelector('.ub-pb'), go = b.querySelector('.ub-go'), pct = dispPct();
    var two = function(a, c){ var e1 = document.createElement('span'), e2 = document.createElement('span'); e1.textContent = a; if(c) e2.textContent = c; t.textContent = ''; t.appendChild(e1); if(c) t.appendChild(e2); };
    if(mode === 'new') two(req ? req.text : 'Update available', '');
    else if(mode === 'dl') two(dInstalling() ? 'Installing' : 'Downloading', '');
    else if(mode === 'note') two('App updated \u2713', '');
    else two('Update ready', '');
    pb.hidden = mode !== 'dl';
    if(mode === 'dl'){
      var tr0 = pb.querySelector('.ub-tr'), fill = tr0.querySelector('i'), lab = pb.querySelector('.ub-pc'), inst = dInstalling();
      tr0.classList.toggle('ind', inst); fill.style.width = inst ? '' : Math.min(100, pct) + '%';
      lab.textContent = inst ? '' : pct + '%';
    }
    go.hidden = mode === 'dl' || mode === 'note'; go.textContent = 'Update & restart';
    b.querySelector('.ub-x').style.display = (mode === 'note' || mode === 'dl' || req) ? 'none' : '';
  }
  window.addEventListener('ayu-update-info', barPaint);
  setInterval(function(){ if(state.store === 'play' && document.body) barPaint(); }, 400);   // follows the screen: gone on App Update, back on the others
  if(document.readyState === 'loading') document.addEventListener('DOMContentLoaded', barPaint);

  // The bottom pop-up styles (Update available, notes, and the full-screen alarm notice)
  function dlgCss(){
      if(!document.getElementById('ayu-upd-dlg-css')){
        var cs = document.createElement('style'); cs.id = 'ayu-upd-dlg-css';
        cs.textContent = '.ayu-upd-dlg{position:fixed;inset:0;z-index:2147483000;display:flex;align-items:flex-end;justify-content:center;background:rgba(15,23,42,.5)}'
          + '.ayu-upd-dlg .ud-card{width:min(520px,100%);max-height:calc(100vh - 36px);max-height:calc(100dvh - 36px);overflow:auto;box-sizing:border-box;background:#fff;color:#1e293b;border-radius:18px 18px 0 0;padding:6px 14px calc(10px + env(safe-area-inset-bottom,0px));box-shadow:0 -10px 40px rgba(0,0,0,.3);font:inherit}'
          + '.ayu-upd-dlg .ud-grab{width:40px;height:3px;border-radius:4px;background:#cbd5e1;margin:0 auto 6px}'
          + '.ayu-upd-dlg .ud-head{display:flex;gap:10px;align-items:center}'
          + '.ayu-upd-dlg:not(.ayu-upd-notesheet) .ud-head{display:flex;justify-content:center;align-items:center;gap:10px}'
          + '.ayu-upd-dlg:not(.ayu-upd-notesheet) .ud-head > div:not(.ud-ic){display:flex;flex-direction:column;align-items:flex-start;text-align:left}'
          + '.ayu-upd-dlg:not(.ayu-upd-notesheet) .ud-ic{width:30px;height:30px}.ayu-upd-dlg:not(.ayu-upd-notesheet) .ud-ic svg{width:17px;height:17px}'
          + '.ayu-upd-dlg:not(.ayu-upd-notesheet) .ud-p{margin:1px 0 0;font-size:.72rem;text-align:left}'
          + '.ayu-upd-dlg .ud-ic{flex:0 0 auto;width:24px;height:24px;border-radius:50%;background:color-mix(in srgb,var(--footer-accent,#6f9a1c) 16%,#fff);color:var(--footer-accent,#6f9a1c);display:flex;align-items:center;justify-content:center}'
          + '.ayu-upd-dlg .ud-ic svg{width:14px;height:14px}'
          + '.ayu-upd-dlg .ud-t{display:block;font-weight:800;font-size:.94rem;color:var(--footer-accent,#6f9a1c)}'
          + '.ayu-upd-dlg .ud-p{margin:0;font-size:.78rem;line-height:1.35;color:#475569}'
          + '.ayu-upd-dlg .ud-btns{display:flex;gap:8px;margin-top:8px}'
          + '.ayu-upd-dlg .ud-btns button{border-radius:10px;padding:3px 12px;font:inherit;font-size:.84rem;line-height:1.25;font-weight:800;cursor:pointer}'
          + '.ayu-upd-dlg .ud-later{flex:1;background:#fff;border:1.5px solid color-mix(in srgb,var(--footer-accent,#6f9a1c) 30%,#fff);color:var(--footer-accent,#6f9a1c)}'
          + '.ayu-upd-dlg .ud-go{flex:2;border:0;background:var(--footer-accent,#6f9a1c);color:#fff}'
          + '.ayu-fs-dlg .ud-card{margin:0;border-radius:18px 18px 0 0;padding-bottom:max(8px,env(safe-area-inset-bottom,0px));position:relative;overflow:hidden}'
          + '.ayu-fs-dlg .ud-hills{display:block;position:absolute;left:0;right:0;bottom:0;width:100%;height:max(8px,env(safe-area-inset-bottom,0px));color:var(--footer-accent,#6f9a1c);pointer-events:none}';
        document.head.appendChild(cs);
      }
  }
  // After an update Android may turn "full-screen alarms" off again (apps outside Google Play). If an alarm is set and it was on before
  // (or never asked): the same pop-up as "Update available", in the colour of the section. Allow opens Android's own switch.
  // "Later" is final; the warning on the Alarms page stays while it is off.
  function fsNotice(tries){
    tries = tries || 0;
    if(typeof P.soundCheck !== 'function') return;
    if(document.getElementById('ayu-setup')){ setTimeout(function(){ fsNotice(tries); }, 5000); return; }   // the set-up sheet is open
    if(document.querySelector('.ayu-upd-dlg') && tries < 6){ setTimeout(function(){ fsNotice(tries + 1); }, 5000); return; }   // one pop-up at a time
    P.soundCheck().then(function(r){
      if(!r || typeof r.fullScreen !== 'boolean') return;   // not asked by this Android
      var list = []; try{ list = window.ayuAlarmList ? window.ayuAlarmList() : []; }catch(e){}
      if(!list.length && tries < 4 && r.fullScreen === false){ setTimeout(function(){ fsNotice(tries + 1); }, 1500); return; }   // alarms may still be loading
      if(!permAsk('fs', r.fullScreen, list.length > 0)) return;
      if(document.getElementById('ayu-fs-card')) return;
      dlgCss();
      var b = document.createElement('div'); b.className = 'ayu-upd-dlg ayu-fs-dlg'; b.id = 'ayu-fs-card'; b.setAttribute('role', 'dialog'); b.setAttribute('aria-modal', 'true'); b.setAttribute('aria-label', 'Full-screen alarms are off');
      b.innerHTML = '<div class="ud-card"><div class="ud-grab"></div><div class="ud-head"><div class="ud-ic"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 22a2 2 0 0 0 2-2h-4a2 2 0 0 0 2 2zM18 16v-5a6 6 0 0 0-12 0v5l-2 2h16z"/></svg></div><div><b class="ud-t">Full-screen alarms are off</b>'
        + '<p class="ud-p">Allow full-screen alarms so they open on a locked phone.</p></div></div>'
        + '<div class="ud-btns"><button type="button" class="ud-later">Later</button><button type="button" class="ud-go">Allow</button></div>'
        + '<svg class="ud-hills" viewBox="0 0 391 70" preserveAspectRatio="none" aria-hidden="true"><path d="M0 40Q90 10 190 38T391 26V70H0Z" fill="currentColor" opacity=".22"/><path d="M0 52Q110 28 220 52T391 44V70H0Z" fill="currentColor" opacity=".42"/><path d="M0 62Q120 46 250 62T391 58V70H0Z" fill="currentColor" opacity=".85"/></svg></div>';
      b.querySelector('.ud-later').addEventListener('click', function(){ ls('ayuAsk_fs', 'done'); b.remove(); });
      b.querySelector('.ud-go').addEventListener('click', function(){ b.remove(); state.openFullScreen(); });
      document.body.appendChild(b);
    }).catch(noop);
  }
  setTimeout(function(){ fsNotice(0); }, 1200);

  // ── Backup files: the web view cannot download the page's own files, so the phone saves them ──
  function toast(text, ms){
    var t = document.getElementById('ayu-toast'); if(t) t.remove();
    t = document.createElement('div'); t.id = 'ayu-toast'; t.setAttribute('role', 'status'); t.textContent = text;
    document.body.appendChild(t); setTimeout(function(){ t.remove(); }, ms || 4500);
  }
  // Any file the page makes for you (the Backup file, the Body / Food / lab PDFs) is saved through the phone.
  function saveDownload(a){
    var href = a.href || '';
    if(!a.download || !/^(blob:|data:)/.test(href)) return false;
    fetch(href).then(function(r){ return r.blob(); }).then(function(b){
      return new Promise(function(res, rej){ var fr = new FileReader(); fr.onload = function(){ res([b, String(fr.result).split(',')[1] || '']); }; fr.onerror = rej; fr.readAsDataURL(b); });
    }).then(function(v){
      var mime = v[0].type || (/\.pdf$/i.test(a.download) ? 'application/pdf' : (/\.json$/i.test(a.download) ? 'application/json' : 'application/octet-stream'));
      return P.saveFile({ name:a.download, base64:v[1], mime:mime });
    }).then(function(r){
      if(r && r.where === 'downloads') toast('Saved to Downloads: ' + r.name);
      else if(r && r.where === 'folder') toast('Saved to Download/AyuBase6: ' + r.name);
    }).catch(function(){ toast('The file could not be saved.'); });
    return true;
  }
  // A file the page kept (an uploaded lab report) is opened in another app on the phone.
  window.ayuOpenBlob = function(url, name){
    return fetch(url).then(function(r){ return r.blob(); }).then(function(b){
      return new Promise(function(res, rej){ var fr = new FileReader(); fr.onload = function(){ res([b, String(fr.result).split(',')[1] || '']); }; fr.onerror = rej; fr.readAsDataURL(b); });
    }).then(function(v){
      var mime = v[0].type || (/\.pdf$/i.test(name || '') ? 'application/pdf' : 'application/octet-stream');
      return P.openFile({ name:name || 'report', base64:v[1], mime:mime });
    }).catch(function(){ toast('The file could not be opened.'); });
  };
  var origClick = HTMLAnchorElement.prototype.click;
  HTMLAnchorElement.prototype.click = function(){ if(saveDownload(this)) return; return origClick.apply(this, arguments); };
  var origDispatch = EventTarget.prototype.dispatchEvent;
  EventTarget.prototype.dispatchEvent = function(ev){
    if(ev && ev.type === 'click' && this instanceof HTMLAnchorElement && saveDownload(this)) return true;
    return origDispatch.apply(this, arguments);
  };
  // a real tap on such a link
  document.addEventListener('click', function(e){
    var a = e.target && e.target.closest && e.target.closest('a[download]');
    if(a && saveDownload(a)) e.preventDefault();
  }, true);

  // ── A tapped notification opens its section, like the web app's notification tap ──
  var ready = false, pendingTap = null;
  function openTap(d){
    if(!ready){ pendingTap = d; return; }
    var key = String(d && d.key || ''), section = String(d && d.section || '');
    try{ if(window.ayuPlan && window.ayuPlan.close) window.ayuPlan.close(); }catch(e){}   // an open menu card or menu page is closed first, so the tapped section is what shows
    if(/^alarm-[a-z]+$/.test(key) && typeof window.ayuShowAlarm === 'function'){ window.ayuShowAlarm(key.slice(6), true); return; }   // the phone's next-alarm tap
    if(section === 'clock'){
      try{ if(typeof switchTab === 'function') switchTab('alerts'); if(window.ayuRemTab) window.ayuRemTab('alarm'); if(window.ayuClockTab) window.ayuClockTab(/^(timer|stopwatch|world)$/.test(key) ? key : 'timer');
        setTimeout(function(){ var c = document.getElementById('rem-alarm-card'); if(c) c.scrollIntoView({ block:'start', behavior:'smooth' }); }, 200); }catch(e){}
      return;
    }
    if(section === 'alerts' || section === 'routines'){
      try{ if(typeof switchTab === 'function') switchTab(section); }catch(e){}
      try{ if(typeof nudgeShowSection === 'function') nudgeShowSection(key); }catch(e){}
    }
    if(section === 'perm') return;   // "Allow alarms" note: the app opens and its Allow card shows at once
    if(section === 'update'){   // a new version, found by the background check
      try{ setTimeout(function(){ if(typeof window.showFooterSection === 'function') window.showFooterSection('backup'); if(typeof window.showFooterSub === 'function') window.showFooterSub('backup','app'); }, 300); }catch(e){}
      return;
    }
    if(section === 'announcements'){   // a new announcement, sent while the app was not in use
      try{ setTimeout(function(){ if(window.ayuPlan && typeof window.ayuPlan.menu === 'function') window.ayuPlan.menu('announcements'); else if(typeof window.showFooterSection === 'function') window.showFooterSection('announcements'); }, 300); }catch(e){}   // always the Alerts tab (Info menu), whatever screen the app was last on
      return;
    }
    try{ if(key && typeof handleNudgeClick === 'function') handleNudgeClick(key, ''); }catch(e){}
  }
  try{ P.addListener('reminderTap', openTap); }catch(e){}

  // ── Buttons on reminders (Done, Turn off this, Turn off all) were used, perhaps with the app closed:
  //    the phone has already acted; here the app does the same (ticks the activity, turns the switch off) ──
  function todayStr(){ var d = new Date(); return d.getFullYear() + '-' + String(d.getMonth() + 1).padStart(2, '0') + '-' + String(d.getDate()).padStart(2, '0'); }
  function applyActions(){
    if(typeof P.takeActions !== 'function') return Promise.resolve(0);
    return P.takeActions().then(function(r){
      var list = (r && r.actions) || [];
      list.forEach(function(a){
        if(!a || !a.key || !a.action) return;
        if(a.action === 'done' && a.day && a.day !== todayStr()) return;   // a tick from an earlier day must not tick today
        if(/^med/.test(String(a.key)) && typeof window.ayuMedAct === 'function'){ try{ window.ayuMedAct(a.key, a.action, a.day, a.at); }catch(e){} return; }   // Medicine: Taken / Skip go into its history
        try{ if(typeof handleNudgeClick === 'function') handleNudgeClick(a.key, a.action); }catch(e){}
      });
      return list.length;
    }).catch(function(){ return 0; });
  }
  try{ P.addListener('reminderAction', function(){ applyActions().then(function(n){ if(n) setTimeout(function(){ sync(true); }, 300); }); }); }catch(e){}

  function quiet(name, test){
    var orig = window[name]; if(typeof orig !== 'function') return;
    window[name] = function(){ if(state.active && test.apply(null, arguments)) return true; return orig.apply(this, arguments); };
  }
  function start(){
    addStyle();
    // Timers in the page for reminders the phone schedules are kept quiet (the phone delivers them).
    quiet('fireAlert', function(){ return true; });
    quiet('fireEyeExAlert', function(){ return true; });
    quiet('notifyRoutine', function(key){
      key = String(key || '');
      return /^end-/.test(key) || (typeof ROUTINE_NOTIFY_ITEMS !== 'undefined' && Object.prototype.hasOwnProperty.call(ROUTINE_NOTIFY_ITEMS, key));
    });
    // Help's notification check asks for the background service: on the phone that is the reminder scheduler.
    var phoneReg = { active:{}, update:function(){ return refreshStatus(); }, getNotifications:function(){ return Promise.resolve([]); },
                     showNotification:function(t, o){ try{ new AyuNotification(t, o); }catch(e){} return Promise.resolve(); } };
    if(typeof window.getNudgeReg === 'function') window.getNudgeReg = function(){ return Promise.resolve(phoneReg); };
    useAnchorForNext(); setTimeout(useAnchorForNext, 1000);
    loadSaved();
    if(typeof window.ayuSaveOffline === 'function'){
      var origSave = window.ayuSaveOffline;
      window.ayuSaveOffline = function(){ return Promise.resolve(origSave.apply(this, arguments)).then(function(r){ return loadSaved().then(function(){ return r; }); }); };
    }
    // The app is installed already: no install buttons (set inline, so the page's own styles cannot bring them back).
    function hideInstall(){ ['install-app-btn','routines-install-app-btn','install-help','routines-install-help'].forEach(function(id){ var el = document.getElementById(id); if(el) el.style.setProperty('display', 'none', 'important'); }); }
    hideInstall(); setTimeout(hideInstall, 1000); setTimeout(hideInstall, 4000);
    // Actions from notification buttons first, so the rules sent to the phone already include them.
    // (after the page's own start-up has drawn its switches)
    setTimeout(function(){ applyActions().then(refreshStatus).then(function(){ setTimeout(function(){ sync(true); }, 300); }); }, 400);
    var soon = null; function syncSoon(){ clearTimeout(soon); soon = setTimeout(function(){ sync(); showBlockedCard(); }, 250); }
    document.addEventListener('change', syncSoon, true);
    document.addEventListener('click', syncSoon, true);
    document.addEventListener('visibilitychange', function(){ if(document.hidden) sync(); else applyActions().then(function(n){ refreshStatus(); if(n) setTimeout(function(){ sync(true); }, 300); }); });
    window.addEventListener('pagehide', function(){ sync(); });
    setInterval(sync, 5000);   // sends only when something changed
    setTimeout(function(){ ready = true; if(pendingTap){ var d = pendingTap; pendingTap = null; openTap(d); } }, 600);
    // Automatic update check: when the app opens, when it comes to the front, and every 2 hours while open (at most one try per 2 hours).
    // A newer version shows the dot on the footer icon and the App Updates tab; Check for update still works by hand.
    var lastAuto = 0;
    function autoUpdate(){
      if(state.store === 'play' || upd.phase === 'downloading' || upd.phase === 'checking') return;
      if(Date.now() - lastAuto < 7200000) return;
      lastAuto = Date.now();
      state.updateCheck().then(function(){
        // right after the app opens the network is often not ready yet: a failed check is tried again after 10 s, 30 s, 1 min and 2 min
        if(!upd.error){ retries = 0; return; }
        if(retries < 4){ var wait = [10000, 30000, 60000, 120000][retries++]; setTimeout(function(){ lastAuto = 0; autoUpdate(); }, wait); }
      });
    }
    var retries = 0;
    window.addEventListener('online', function(){ lastAuto = 0; retries = 0; autoUpdate(); });
    storeP.then(autoUpdate);
    document.addEventListener('visibilitychange', function(){ if(!document.hidden) autoUpdate(); });
    setInterval(autoUpdate, 600000);
  }
  if(document.readyState === 'loading') document.addEventListener('DOMContentLoaded', start, { once:true }); else start();
})();
