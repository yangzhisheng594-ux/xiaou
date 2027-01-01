import fs from 'node:fs';
const SRC = 'D:/work/xiaou/_bak/drop2026-index-5.1.3-restore.html';
const OUT = 'D:/work/xiaou/_tmp/v530.html';
let s = fs.readFileSync(SRC, 'utf8');
const rep = (a, b) => { if (!s.includes(a)) throw new Error('MISS: ' + a.slice(0, 60)); s = s.replace(a, b); };

/* ---------- 1. 侧视离场战机 sprite（3/4 斜侧视角，机头朝右上，高精度像素 200×150） ---------- */
const SIDE = `  // —— 离场战机（3/4 斜侧视角，机头朝右上，金座舱/大三角翼/外倾双垂尾/炽热双喷口）——
  ART.playerSide = grid(200, 150, G => {
  const w = 200, h = 150;
  const rows = [];
  for (let y = 0; y < h; y++) rows.push(new Array(w).fill('.'));
  const put = (x, y, ch) => { x = Math.round(x); y = Math.round(y); if (x < 0 || y < 0 || x >= w || y >= h) return; rows[y][x] = ch; };
  const get = (x, y) => { x = Math.round(x); y = Math.round(y); return (x < 0 || y < 0 || x >= w || y >= h) ? '.' : rows[y][x]; };

  // —— 3/4 投影：x 沿机身（+机头），y 横向（+近侧/朝观者），z 向上 ——
  const ANG = -0.62;
  const DX = Math.cos(ANG), DY = Math.sin(ANG);
  const PX = -Math.sin(ANG), PY = Math.cos(ANG);
  const SQ = 0.6, OX = 100, OY = 76;
  const P3 = (x, y, z) => [OX + x * DX + y * PX * SQ, OY + x * DY + y * PY * SQ - (z || 0)];
  const inv = (sx, sy) => { const dx = sx - OX, dy = sy - OY; return [dx * DX + dy * DY, (dx * PX + dy * PY) / SQ]; };

  function inPoly(px, py, pts) {
    let inside = false;
    for (let i = 0, j = pts.length - 1; i < pts.length; j = i++) {
      const xi = pts[i][0], yi = pts[i][1], xj = pts[j][0], yj = pts[j][1];
      if (((yi > py) !== (yj > py)) && (px < (xj - xi) * (py - yi) / (yj - yi) + xi)) inside = !inside;
    }
    return inside;
  }
  const S = (pts) => pts.map(p => P3(p[0], p[1], p[2] || 0));
  function fill(scr, fn) {
    let minx = 1e9, maxx = -1e9, miny = 1e9, maxy = -1e9;
    for (const [x, y] of scr) { minx = Math.min(minx, x); maxx = Math.max(maxx, x); miny = Math.min(miny, y); maxy = Math.max(maxy, y); }
    for (let y = Math.floor(miny); y <= Math.ceil(maxy); y++) {
      for (let x = Math.floor(minx); x <= Math.ceil(maxx); x++) {
        if (!inPoly(x, y, scr)) continue;
        const ch = fn(x, y, scr);
        if (ch) put(x, y, ch);
      }
    }
  }
  function surf(scr, base, lit, sh, top) {
    fill(scr, (x, y) => {
      const up = !inPoly(x, y - 1, scr), dn = !inPoly(x, y + 1, scr), lf = !inPoly(x - 1, y, scr), rt = !inPoly(x + 1, y, scr);
      if (top && up) return top;
      if (up || rt) return lit;
      if (dn || lf) return sh;
      return base;
    });
  }
  function line3(a, b, ch, cond) {
    const p = P3(a[0], a[1], a[2] || 0), q = P3(b[0], b[1], b[2] || 0);
    const n = Math.ceil(Math.max(Math.abs(q[0] - p[0]), Math.abs(q[1] - p[1])) * 2.2);
    for (let k = 0; k <= n; k++) {
      const t = k / n, x = Math.round(lerp(p[0], q[0], t)), y = Math.round(lerp(p[1], q[1], t));
      if (!cond || cond(x, y)) put(x, y, ch);
    }
  }
  const lerp = (a, b, t) => a + (b - a) * t;

  // ================== 远侧垂尾 ==================
  {
    const FIN2 = [[-62, -10.5, 5], [-80, -10.5, 5], [-88, -16.5, 31], [-74, -16.5, 31]];
    const scr = S(FIN2);
    fill(scr, (x, y) => {
      const rt = !inPoly(x + 1, y, scr), dn = !inPoly(x, y + 1, scr);
      if (rt) return 'V';
      if (dn) return 'X';
      return 'X';
    });
    const band = S([[-86, -16.2, 30.4], [-76, -16.2, 30.4], [-74.8, -16.2, 27], [-84.8, -16.2, 27]]);
    fill(band, () => 'o');
  }
  // ================== 远侧主翼 ==================
  {
    const wing = S([[18, -11, 0], [-38, -66, 0], [-48, -64, 0], [-64, -10, 0]]);
    fill(wing, (x, y) => {
      const dn = !inPoly(x, y + 1, wing), up = !inPoly(x, y - 1, wing);
      if (dn) return 'Z';
      if (up) return 'X';
      const [lx, ly] = inv(x, y);
      const st = Math.sin((lx * 0.5 - ly * 0.8) * 0.22);
      return st > 0.35 ? 'X' : 'Z';
    });
    // 远翼前缘亮线
    line3([18, -11, 0.4], [-38, -66, 0.4], 'V');
    line3([19.5, -12.5, 0.8], [-35, -63, 0.8], 'Y', (x, y) => get(x, y) !== '.');
  }
  // ================== 远侧平尾 ==================
  {
    const st = S([[-70, -9, 0], [-84, -35, 0], [-96, -36, 0], [-97, -9, 0]]);
    fill(st, (x, y) => {
      const dn = !inPoly(x, y + 1, st), up = !inPoly(x, y - 1, st);
      if (dn) return 'Z';
      if (up) return 'V';
      return 'X';
    });
  }

  // ================== 机身 ==================
  const ST = [[-106, 8.2, 5.2], [-100, 9.2, 5.8], [-88, 10.6, 6.4], [-70, 12.2, 7.0], [-40, 13.2, 7.6], [0, 12.8, 7.6], [30, 11.6, 7.2], [56, 10.2, 6.6], [76, 7.8, 5.0], [92, 4.6, 2.6], [102, 1.8, 1.0], [108, 0.2, 0.2]];
  const zB = (x) => -5.0 - Math.max(0, 1 - Math.abs(x + 40) / 70) * 1.8;
  const lerpArr = (x, idx) => {
    for (let i = 0; i < ST.length - 1; i++) {
      if (x <= ST[i][0] && x >= ST[i + 1][0]) return lerp(ST[i][idx], ST[i + 1][idx], (ST[i][0] - x) / (ST[i][0] - ST[i + 1][0]));
    }
    return x > ST[0][0] ? ST[0][idx] : ST[ST.length - 1][idx];
  };
  const wx = (x) => lerpArr(x, 1), zt = (x) => lerpArr(x, 2);

  // 近侧面（暗）
  {
    const side = [];
    for (let i = 0; i < ST.length; i++) side.push([ST[i][0], ST[i][1] * 0.92, ST[i][2] - 0.6]);
    for (let i = ST.length - 1; i >= 0; i--) side.push([ST[i][0], ST[i][1] * 0.74, zB(ST[i][0])]);
    const scr = S(side);
    fill(scr, (x, y) => {
      const dn = !inPoly(x, y + 1, scr);
      if (dn) return 'X';
      const [lx, ly] = inv(x, y);
      const st = Math.sin((lx * 0.45 + ly * 1.3) * 0.24);
      return st > 0.32 ? 'V' : (st < -0.55 ? 'X' : 'Z');
    });
    // 侧面蒙皮缝
    for (const sx of [60, 20, -22, -58]) line3([sx, 12.2, 2], [sx, 9.6, -4.6], 'X', (x, y) => inPoly(x, y, scr));
  }
  // 机背（亮面）
  {
    const top = [];
    for (let i = 0; i < ST.length; i++) top.push([ST[i][0], ST[i][1], ST[i][2]]);
    for (let i = ST.length - 1; i >= 0; i--) top.push([ST[i][0], -ST[i][1], ST[i][2]]);
    const scr = S(top);
    fill(scr, (x, y) => {
      const [lx, ly] = inv(x, y);
      const st = Math.sin((lx * 0.5 - ly * 0.9) * 0.2);
      return st > 0.5 ? 'Z' : (st < -0.72 ? 'U' : 'V');
    });
    for (const sx of [82, 68, 26, -6, -44]) line3([sx, 10, 6.8], [sx, -10, 6.8], 'Z', (x, y) => inPoly(x, y, scr));
  }
  // 脊线亮青（机背近侧棱线，贯穿）
  {
    for (let x = -106; x <= 104; x += 1.2) {
      if (x > 34 && x < 70) continue;      // 座舱段留空
      const p = P3(x, wx(x) * 0.93, zt(x) - 0.2);
      put(p[0], p[1], 'Y');
    }
  }
  // 雷达罩分缝
  line3([88, 4.4, 2.4], [88, -4.4, 2.4], 'Y');
  line3([88, 4.4, -4.8], [88, -4.4, -4.8], 'X');
  for (let k = 0; k < 30; k++) { const t = k / 29; const p = P3(88, lerp(4.4, -4.4, t), lerp(1.6, -4.8, t)); if (get(p[0], p[1]) !== '.') put(p[0], p[1], 'X'); }

  // ================== 近侧主翼 ==================
  {
    const WING = [[22, 11.5, 0.6], [-36, 68, 0.2], [-49, 65, 0], [-64, 11, 0.4]];
    const scr = S(WING);
    fill(scr, (x, y) => {
      const up = !inPoly(x, y - 1, scr), dn = !inPoly(x, y + 1, scr), rt = !inPoly(x + 1, y, scr);
      if (up) return 'U';
      if (dn) return 'X';
      const [lx, ly] = inv(x, y);
      const rb = ly % 32;
      if (rb > 15 && rb < 23) return 'Z';
      // 撕裂迷彩条纹（斜向）
      const a = (lx * 0.35 - ly * 0.9) * 0.24 + Math.sin(ly * 0.18) * 0.6;
      if (a > 0.7) return 'Z';
      if (a < -0.82) return 'U';
      return 'V';
    });
    // 前缘亮青粗棱线
    line3([24.5, 12.5, 0.8], [-36, 68.5, 0.5], 'Y');
    line3([26.5, 12.8, 0.8], [-34.5, 67, 0.5], 'U');
    // 面板缝
    for (const d of [0.3, 0.62]) {
      const px0 = lerp(22, -64, d), py0 = lerp(11.5, 11, d);
      const px1 = lerp(-36, -49, d), py1 = lerp(68, 65, d);
      line3([px0, py0, 0.7], [lerp(px0, px1, 0.55), lerp(py0, py1, 0.55), 0.5], 'Z', (x, y) => inPoly(x, y, scr) && get(x, y) !== 'Y');
    }
    // 翼尖橙色端条
    for (let k = 0; k < 8; k++) {
      const p = P3(-39 - k * 1.15, 66.4 - k * 0.35, 0.2);
      put(p[0], p[1], k < 4 ? 'Q' : 'o'); put(p[0], p[1] + 1, 'o');
    }

  }

  // ================== 近侧平尾 ==================
  {
    const st = S([[-68, 10, 0.4], [-80, 42, 0.2], [-95, 42, 0], [-97, 10, 0.4]]);
    fill(st, (x, y) => {
      const up = !inPoly(x, y - 1, st), dn = !inPoly(x, y + 1, st), rt = !inPoly(x + 1, y, st);
      if (up) return 'Y';
      if (dn) return 'X';
      const [lx, ly] = inv(x, y);
      return Math.sin((lx + ly) * 0.2) > 0.3 ? 'Z' : 'V';
    });
    for (let k = 0; k < 5; k++) { const p = P3(-81 - k * 1.2, 41.4 - k * 0.2, 0.2); put(p[0], p[1], 'o'); put(p[0], p[1] - 1, 'Q'); }
  }

  // ================== 进气道（机腹侧斜切，黑口+亮唇） ==================
  {
    const m = S([[34, 12.8, 0.8], [31, 13.4, -4.4], [10, 13.0, -4.6], [12.5, 12.6, 0.4]]);
    fill(m, (x, y) => {
      const dn = !inPoly(x, y + 1, m);
      if (dn) return 'V';
      return 'J';
    });
    line3([34.5, 12.8, 0.8], [31.5, 13.4, -4.4], 'Y');
    line3([33, 12.9, 0.4], [30, 13.2, -4.2], 'U');
    line3([34, 12.8, 0.6], [12.5, 12.6, 0.4], 'X');
  }

  // ================== 近侧垂尾（高、外倾、橙带） ==================
  {
    const FIN = [[-50, 10.5, 5.4], [-74, 10.5, 5.4], [-86, 18.5, 37], [-68, 18.5, 37]];
    const scr = S(FIN);
    fill(scr, (x, y) => {
      const up = !inPoly(x, y - 1, scr), dn = !inPoly(x, y + 1, scr), rt = !inPoly(x + 1, y, scr), lf = !inPoly(x - 1, y, scr);
      if (rt) return 'Y';
      if (up) return 'U';
      if (dn) return 'Z';
      if (lf) return 'Z';
      const [lx] = inv(x, y);
      return Math.sin(lx * 0.42 + y * 0.1) > 0.2 ? 'V' : 'Z';
    });
    // 顶部橙色识别带
    const band = S([[-83.5, 18.2, 36.2], [-70.5, 18.2, 36.2], [-69.5, 18.4, 32.4], [-82.5, 18.4, 32.4]]);
    fill(band, (x, y) => !inPoly(x, y - 1, band) ? 'Q' : 'o');
    // 方向舵缝
    line3([-62, 12.4, 9.5], [-78, 17.2, 31], 'X', (x, y) => inPoly(x, y, scr) && get(x, y) !== 'Y');
  }

  // ================== 尾喷口 ==================
  function nozzle(cx, cy, rx, ry, near) {
    for (let yy = -Math.ceil(ry); yy <= Math.ceil(ry); yy++) {
      for (let xx = -Math.ceil(rx); xx <= Math.ceil(rx); xx++) {
        const r = Math.sqrt((xx / rx) * (xx / rx) + (yy / ry) * (yy / ry));
        const x = Math.round(cx + xx), y = Math.round(cy + yy);
        if (r > 1) continue;
        if (!near) { put(x, y, r > 0.72 ? 'F' : (r > 0.42 ? 'T' : 'Q')); continue; }
        if (r > 0.9) put(x, y, 'D');
        else if (r > 0.74) put(x, y, 'I');
        else if (r > 0.52) put(x, y, 'T');
        else if (r > 0.3) put(x, y, 'Q');
        else put(x, y, 'S');
      }
    }
    if (near) { put(cx - 1, cy, 'W'); put(cx, cy, 'W'); put(cx + 1, cy, 'S'); put(cx, cy + 1, 'S'); }
  }
  {
    const nf = P3(-104, -5.6, 0.4), nn = P3(-103, 5.8, 0.2);
    nozzle(nf[0], nf[1], 5.2, 3.8, false);
    nozzle(nn[0], nn[1], 6.0, 4.4, true);
  }

  // ================== 金色座舱泡罩 ==================
  {
    const cx = 50, rx = 19, ry = 6.4;
    for (let sx = cx - rx; sx <= cx + rx; sx += 0.32) {
      for (let sy = -ry; sy <= ry; sy += 0.32) {
        const dx = (sx - cx) / rx, dy = sy / ry;
        const r = dx * dx + dy * dy;
        if (r > 1) continue;
        const dome = Math.sqrt(1 - r);
        const p = P3(sx, sy, zt(sx) + 0.8 + dome * 4.8);
        let ch;
        if (r > 0.84) ch = 'H';
        else if (r > 0.72) ch = 'B';
        else {
          const lit = dome * 0.55 + (-dy) * 0.22 + Math.max(0, -dx) * 0.16;
          if (lit > 0.62) ch = 'W';
          else if (lit > 0.48) ch = 'S';
          else if (lit > 0.34) ch = 'y';
          else if (lit > 0.18) ch = 'Q';
          else ch = 'o';
        }
        if (Math.abs(sx - (cx + 6)) < 0.36) ch = 'H';
        put(p[0], p[1], ch);
      }
    }
    const hp = P3(cx - 5, -2.6, zt(cx) + 5.6);
    put(hp[0], hp[1], 'W'); put(hp[0] + 1, hp[1], 'W'); put(hp[0], hp[1] - 1, 'W');
  }

  // ================== 小标识 ==================
  {
    const e = P3(16, 10.6, 5.0); put(e[0], e[1], 'o'); put(e[0] + 1, e[1], 'y');
    const nose = P3(110, 0, 0.4); put(nose[0], nose[1], 'w'); put(nose[0] + 1, nose[1], 'W');
  }


    for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) if (rows[y][x] !== '.') G.put(x, y, rows[y][x]);
  });

`;
rep('  // 烘焙：自动 1px 描边', SIDE + '  // 烘焙：自动 1px 描边');
// 离场战机专用色阶（深蓝隐身涂装 + 亮青轮廓光）
rep("    o: '#ff7a29', r: '#ff3b7b', R: '#a8174a', p: '#b45cff', P: '#5b2a9e', b: '#6fa8ff', s: '#2a3a6a'\n  };",
  "    o: '#ff7a29', r: '#ff3b7b', R: '#a8174a', p: '#b45cff', P: '#5b2a9e', b: '#6fa8ff', s: '#2a3a6a',\n    A: '#eef4fc', B: '#cfdae8', D: '#9dabbd', E: '#7e8ca0', F: '#5c6a7e', H: '#3b4658', I: '#1d2532', J: '#0d1219', K: '#a8ecff', L: '#3ea3d8', M: '#1a5d8c', N: '#0b2d45', Q: '#ff9b3d', S: '#ffe08a', T: '#ff5a1f', Z: '#1f3354', V: '#2c4c78', U: '#4878ab', Y: '#8fe6ff', X: '#0c1524'\n  };");
/* ---------- 2. 离场动画（满屏坏词敌机 → 烟花爆裂 → 金色好词扑棱喷涌 → 一飞冲天定格） ---------- */
const FLY = `  // ---------- 战机离场动画（通关演出 ~7.5 秒，点屏跳过） ----------
  const FLY_BAD = ['挂科', '补考', '重修', '延毕', '清考', '查重', '绩点垫底', '早八', '点名', '突击考试', '实验报告', '抢课', '断网', '停水', '查寝', '占座'];
  const FLY_GOOD = ['满绩', '奖学金', '综测第一', '国奖', '保研', '上岸', 'A+', '绩点4.0', '直博', '评优', '论文过', 'offer', '转正', '高分', '奖金', '脱非入欧', '全科通过', '专业第一', '银奖', '国二', '上岸985', '卷王', '稳过', '高分飘过', '一次过', '不挂科', '过过过', '一等奖', '金牌', '稳如老狗', '没有重考', '绩点狂飙'];
  const FLY_FOE = ['grunt', 'mid', 'elite', 'thief', 'snore', 'drill'];
  const FLY_T = { wave: 1.05, good0: 1.3, good1: 4.15, lock: 4.45, title: 4.7, end: 7.5 };
  const FLY_SC = 1.32;
  const FLY_ROT = -0.165;
  const FLY_ANG = -0.62;
  const FLY_LINE = '祝你2027奖学金拿到手软！';
  let fly = null;

  function rrect(ctx, x, y, w, h, r) {
    r = Math.min(r, w / 2, h / 2);
    ctx.beginPath();
    ctx.moveTo(x + r, y);
    ctx.arcTo(x + w, y, x + w, y + h, r);
    ctx.arcTo(x + w, y + h, x, y + h, r);
    ctx.arcTo(x, y + h, x, y, r);
    ctx.arcTo(x, y, x + w, y, r);
    ctx.closePath();
  }

  // 画面中央留白椭圆（飞机 + 弧形祝福语区域），好词/标签一律避让
  function inCenterZone(x, y, pu, pv) {
    const dx = (x - W * 0.5) / pu, dy = (y - H * 0.42) / pv;
    return dx * dx + dy * dy < 1;
  }

  function startFlyaway() {
    S.mode = 'fly';
    S.boss = null; S.alarm = 0;
    enemies = []; ebullets = []; bullets = []; pickups = [];
    parts = []; rings = []; pops = [];
    setRage(false);
    document.getElementById('pauseBtn').style.display = 'none';
    setMusic('stage');
    SFX.stage();
    fly = buildFly();
  }

  function buildFly() {
    const F = {
      t: 0, done: false, still: false,
      x: W * 0.5, y: H * 0.42, wx: W * 0.5, wy: H * 0.42, sc: FLY_SC, ang: FLY_ROT,
      foes: [], gwords: [], slots: [], poolG: FLY_GOOD.slice(),
      waveOn: false, waveT: 0, killSfx: 0, goodCd: 0.04, lockOn: false, flash: 0
    };
    for (let i = F.poolG.length - 1; i > 0; i--) { const j = (Math.random() * (i + 1)) | 0; const q = F.poolG[i]; F.poolG[i] = F.poolG[j]; F.poolG[j] = q; }
    // 敌机云：9 行错位铺满全屏，带坏词
    let wi = 0;
    for (let r = 0; r < 9; r++) {
      const n = r % 2 ? 5 : 6;
      for (let c = 0; c < n; c++) {
        const key = FLY_FOE[(Math.random() * FLY_FOE.length) | 0];
        const spr = SPR[key] || SPR.grunt;
        const sc = 1.55 + Math.random() * 0.55;
        const sx = clamp((c + (r % 2 ? 0.5 : 0) + 0.5) / 6 * W + rnd(-16, 16), 26, W - 26);
        const sy = clamp(58 + r * 92 + rnd(-20, 20), 46, H - 70);
        F.foes.push({
          key, sc, sx, sy, x: sx, y: sy, ph: Math.random() * 6.283,
          word: FLY_BAD[wi++ % FLY_BAD.length], elite: key === 'elite', dead: false,
          hq: (spr.artH + spr.pad * 2) * sc
        });
      }
    }
    // 金色好词落位槽：4/3 列交错大字密铺满全屏（壁纸式），只让出弧字带与飞机轴区
    for (let r = 0; r < 19; r++) {
      const xs = (r % 2 === 0) ? [68, 186, 304, 422] : [127, 245, 363];
      for (const bx of xs) {
        if (Math.random() < 0.04) continue;
        const x = clamp(bx + rnd(-3, 3), 64, W - 64);
        const y = clamp(26 + r * 44 + rnd(-3, 3), 24, H - 24);
        if (inTitleBand(x, y) || inPlaneZone(x, y)) continue;
        F.slots.push([x, y]);
      }
    }
    for (let i = F.slots.length - 1; i > 0; i--) { const j = (Math.random() * (i + 1)) | 0; const q = F.slots[i]; F.slots[i] = F.slots[j]; F.slots[j] = q; }
    return F;
  }

  // 击杀烟花：爆炸核 + 彩色双环 + 星芒碎片
  function flyFirework(x, y, sz) {
    boomFx(x, y, '#ff5f8a', sz, Math.random() < 0.28);
    const cols = ['#ffd166', '#ff7ab8', '#7fe9ff', '#b6ff7a', '#fff3c4'];
    const c1 = cols[(Math.random() * cols.length) | 0], c2 = cols[(Math.random() * cols.length) | 0];
    rings.push({ x, y, r: sz * 0.25, mr: sz * 3.6, life: 1, decay: 2.4, col: c1, w: 2 });
    for (let i = 0; i < 16; i++) {
      const a = (i / 16) * Math.PI * 2 + Math.random() * 0.25, v = rnd(2.4, 5.6) * (sz / 11);
      parts.push({ x, y, vx: Math.cos(a) * v, vy: Math.sin(a) * v, g: 0.085, life: 1, decay: 1.25,
        col: i % 2 ? c1 : c2, sz: rnd(2.2, 3.8), drag: 0.93, glow: i % 4 === 0 });
    }
  }

  function spawnGold(F) {
    const s = F.slots.pop(); if (!s) return;
    if (!F.poolG.length) { F.poolG = FLY_GOOD.slice(); for (let i = F.poolG.length - 1; i > 0; i--) { const j = (Math.random() * (i + 1)) | 0; const q = F.poolG[i]; F.poolG[i] = F.poolG[j]; F.poolG[j] = q; } }
    const txt = F.poolG.pop();
    const a = Math.random() * 6.283;
    F.gwords.push({
      txt, sx: F.wx + Math.cos(a) * 34, sy: F.wy + Math.sin(a) * 24,
      tx: s[0], ty: s[1], t: 0, ph: Math.random() * 6.283,
      rot: rnd(-0.08, 0.08), size: 20.5 + Math.random() * 3.0, sc: 0.5, x: F.wx, y: F.wy, r: 0
    });
    if (typeof SFX.flutter === 'function') SFX.flutter();
  }

  function updateFly(dt) {
    const F = fly; if (!F || F.still) return;
    F.t += dt;
    const t = F.t, k60 = dt * 60;
    if (F.flash > 0) F.flash = Math.max(0, F.flash - dt * 3.4);

    for (const p of parts) { p.x += p.vx * k60; p.y += p.vy * k60; p.vy += p.g * k60; if (p.drag) { const d = Math.pow(p.drag, k60); p.vx *= d; p.vy *= d; } p.life -= dt * (p.decay || 1.5); }
    parts = parts.filter(p => p.life > 0).slice(-900);
    for (const r of rings) { r.r += (r.mr - r.r) * dt * 9 + 0.4; r.life -= dt * (r.decay || 2.2); }
    rings = rings.filter(r => r.life > 0);

    // —— 飞机：全程居中斜向上 45°，定格瞬间蓄力放大 ——
    const cx = W * 0.5, cy = H * 0.42;
    const inK = Math.min(1, t / 0.5), inE = 1 - Math.pow(1 - inK, 3);
    const lk = t >= FLY_T.lock ? Math.min(1, (t - FLY_T.lock) / 0.32) : 0;
    const lkE = 1 - Math.pow(1 - lk, 3);
    F.x = cx - (1 - inE) * 120 + Math.sin(t * 1.3) * 4 * lkE;
    F.y = cy + (1 - inE) * 80 + Math.sin(t * 2.1) * 3.5 * (1 - lkE * 0.6) - lkE * 4;
    F.ang = FLY_ROT + Math.sin(t * 1.7) * 0.03 + (1 - inE) * 0.22 - lkE * 0.045;
    F.sc = FLY_SC * (1 + Math.sin(t * 3.1) * 0.015 + lkE * 0.12);
    const bt = t - FLY_T.wave;
    if (bt > 0 && bt < 0.45) {
      const b = 1 - bt / 0.45;
      F.sc += b * 0.14;
      F.x += b * 13;
      F.y -= b * 13;
    }

    // 敌机合围 → 冲击波清屏
    if (t < FLY_T.wave) {
      const k = Math.min(1, t / FLY_T.wave), e = 1 - Math.pow(1 - k, 2);
      for (const eo of F.foes) {
        eo.x = eo.sx + (F.wx - eo.sx) * 0.10 * e + Math.sin(t * 2.6 + eo.ph) * 3;
        eo.y = eo.sy + Math.sin(t * 3.4 + eo.ph * 2) * 4 + e * 16;
      }
    } else {
      if (!F.waveOn) {
        F.waveOn = true; F.waveT = 0;
        F.wx = F.x; F.wy = F.y;
        S.shake = Math.min(18, S.shake + 12);
        F.flash = 1;
        SFX.flyWave();
        vibrate(40);
        rings.push({ x: F.wx, y: F.wy, r: 18, mr: 300, life: 1, decay: 1.5, col: '#ffe9a8', w: 3 });
        rings.push({ x: F.wx, y: F.wy, r: 8, mr: 74, life: 1, decay: 3.2, col: '#fff6d8', w: 0, core: 1 });
      }
      F.waveT += dt;
      const R = F.waveT * 840;
      for (const eo of F.foes) {
        if (eo.dead) continue;
        if (Math.hypot(eo.x - F.wx, eo.y - F.wy) <= R) {
          eo.dead = true;
          flyFirework(eo.x, eo.y, 7.4 + eo.sc * 2.6 + Math.random() * 2);
          F.killSfx -= 1;
          if (F.killSfx <= 0) { F.killSfx = 2; SFX.kill(eo.elite); }
          S.shake = Math.min(18, S.shake + 1.5);
        }
      }
    }

    // 金色好词：大字扑棱扑棱往外溢
    if (t >= FLY_T.good0 && t < FLY_T.good1) {
      F.goodCd -= dt;
      while (F.goodCd <= 0 && F.slots.length) { spawnGold(F); F.goodCd += 0.042; }
    }
    for (const w of F.gwords) {
      w.t += dt;
      const k = Math.min(1, w.t / 0.34), e = 1 - Math.pow(1 - k, 3);
      const ov = k < 1 ? Math.sin(k * Math.PI) : 0;
      w.x = w.sx + (w.tx - w.sx) * e;
      w.y = w.sy + (w.ty - w.sy) * e + Math.sin(w.t * 11 + w.ph) * (1 - k) * 9 + Math.sin(w.t * 4.4 + w.ph) * 3.2;
      w.r = w.rot + Math.sin(w.t * 7.2 + w.ph) * (0.2 * (1 - k) + 0.045);
      w.sc = (0.5 + 0.5 * e) * (1 + ov * 0.16) * (1 + Math.sin(w.t * 6.4 + w.ph) * 0.035);
    }

    // 定格冲击：集中线收拢 + 震屏 + 重音
    if (!F.lockOn && t >= FLY_T.lock) {
      F.lockOn = true;
      S.shake = Math.min(18, S.shake + 13);
      F.flash = Math.max(F.flash, 0.85);
      F.wx = cx; F.wy = cy;
      if (typeof SFX.stamp === 'function') SFX.stamp();
      vibrate([0, 30, 30, 60]);
      rings.push({ x: cx, y: cy, r: 10, mr: 96, life: 1, decay: 3.4, col: '#ffe9a8', w: 2.2 });
      rings.push({ x: cx, y: cy, r: 6, mr: 58, life: 1, decay: 3.8, col: '#9fe8ff', w: 0, core: 1 });
    }

    if (t > FLY_T.end) endFly();
  }

  function endFly() {
    if (!fly || fly.done) return;
    fly.done = true; fly = null;
    document.getElementById('pauseBtn').style.display = '';
    endRun(true);
  }

  function drawFlyFlame(F) {
    const s = F.sc, t = F.t;
    const flick = 0.72 + 0.28 * Math.sin(t * 47 + Math.sin(t * 23) * 2);
    const boost = (t >= FLY_T.lock) ? 1.55 : (t >= FLY_T.wave ? 1.25 : 1);
    const L0 = (52 + 16 * flick) * s * 0.58 * boost;
    const w0 = 5.4 * s;
    const noz = [[-81.8 * s, 63.7 * s, 1], [-86.4 * s, 58.2 * s, 0.62]];
    g.save();
    g.globalCompositeOperation = 'lighter';
    for (const nz of noz) {
      const L = L0 * nz[2], w = w0 * nz[2];
      g.save();
      g.translate(nz[0], nz[1]);
      g.rotate(FLY_ANG);
      const grd = g.createLinearGradient(0, 0, -L, 0);
      grd.addColorStop(0, 'rgba(255,190,80,.9)');
      grd.addColorStop(0.4, 'rgba(255,96,24,.62)');
      grd.addColorStop(1, 'rgba(255,40,0,0)');
      g.fillStyle = grd;
      g.beginPath();
      g.moveTo(0, -w);
      g.lineTo(-L, Math.sin(t * 55) * 2 * nz[2]);
      g.lineTo(0, w);
      g.closePath(); g.fill();
      g.fillStyle = 'rgba(255,220,110,.9)';
      g.beginPath();
      g.moveTo(0, -w * 0.55); g.lineTo(-L * 0.62, Math.sin(t * 61 + 1.2) * 1.5); g.lineTo(0, w * 0.55);
      g.closePath(); g.fill();
      g.fillStyle = 'rgba(255,250,230,.95)';
      g.beginPath();
      g.moveTo(0, -w * 0.3); g.lineTo(-L * 0.34, 0); g.lineTo(0, w * 0.3);
      g.closePath(); g.fill();
      const gr = g.createRadialGradient(0, 0, 0, 0, 0, w * 3.4);
      gr.addColorStop(0, 'rgba(255,225,160,.7)');
      gr.addColorStop(1, 'rgba(255,120,20,0)');
      g.fillStyle = gr;
      g.beginPath(); g.arc(0, 0, w * 3.4, 0, Math.PI * 2); g.fill();
      g.restore();
    }
    g.restore();
  }

  // 背景速度线：阶段一斜向流线；锁定后日本漫画「集中线」（四周放射、中央椭圆留白、逐帧手绘震颤）
  function drawMangaLines(t) {
    const cx = W * 0.5, cy = H * 0.42;
    if (t < FLY_T.lock) {
      g.save();
      g.translate(W / 2, H / 2);
      g.rotate(-Math.PI / 4);
      for (let i = 0; i < 34; i++) {
        const v = 520 + (i % 7) * 160;
        const len = 90 + (i % 6) * 70;
        const span2 = 1350;
        const x = span2 * 0.26 - ((t * v + i * 173) % span2);
        const y = ((i * 47.7) % (H + 240)) - (H + 240) / 2;
        const th = (i % 7 === 0) ? 2.6 : (i % 3 === 0 ? 1.8 : 1.2);
        const gold = i % 7 === 0;
        const al = (gold ? 0.26 : 0.16) + (i % 4) * 0.03;
        g.fillStyle = gold ? 'rgba(255,222,150,' + al.toFixed(2) + ')' : 'rgba(160,205,255,' + al.toFixed(2) + ')';
        g.beginPath();
        g.moveTo(Math.round(x), Math.round(y));
        g.lineTo(Math.round(x + len), Math.round(y - th));
        g.lineTo(Math.round(x + len), Math.round(y + th));
        g.closePath(); g.fill();
      }
      g.restore();
      return;
    }
    const lt = t - FLY_T.lock;
    const conv = 1 - Math.pow(1 - Math.min(1, lt / 0.45), 3);
    const ramp = Math.min(1, 0.55 + lt * 1.8);
    const ax = (270 - 66 * conv) + Math.sin(t * 9.5) * 5;
    const by = (196 - 40 * conv) + Math.sin(t * 11.3 + 1) * 4;
    const fr = Math.floor(t * 30);
    const hash = (n) => { let h = (Math.imul(n, 374761393) + Math.imul(fr, 668265263)) | 0; h = Math.imul(h ^ (h >>> 13), 1274126177); h = h ^ (h >>> 16); return ((h >>> 0) % 10000) / 10000; };
    g.save();
    for (let i = 0; i < 104; i++) {
      const base = (i / 104) * Math.PI * 2;
      const ang = base + (hash(i * 3 + 1) - 0.5) * 0.05;
      const ca = Math.cos(ang), sa = Math.sin(ang);
      const re = (ax * by) / Math.sqrt(by * by * ca * ca + ax * ax * sa * sa);
      const r0 = re + 4 + hash(i * 7 + 2) * 30 + Math.sin(t * 31 + i * 1.7) * 5;
      const r1 = 1060;
      const thick = (i % 7 === 0) ? (8 + hash(i * 5) * 6) : ((i % 4 === 0) ? (3.2 + hash(i * 5) * 2.6) : (1.0 + hash(i * 5) * 1.5));
      const px = -sa, py = ca;
      const x0 = cx + ca * r0, y0 = cy + sa * r0;
      const x1 = cx + ca * r1, y1 = cy + sa * r1;
      let col;
      if (i % 7 === 0) col = i % 14 === 0 ? 'rgba(255,225,150,' : 'rgba(255,255,255,';
      else if (i % 4 === 0) col = 'rgba(190,230,255,';
      else col = 'rgba(255,255,255,';
      const al = Math.min(0.95, ramp * ((i % 7 === 0) ? 0.62 : 0.5 + hash(i * 9 + 3) * 0.42));
      g.fillStyle = col + al.toFixed(3) + ')';
      g.beginPath();
      g.moveTo(x0, y0);
      g.lineTo(x1 + px * thick, y1 + py * thick);
      g.lineTo(x1 - px * thick, y1 - py * thick);
      g.closePath(); g.fill();
    }
    // 中环短促墨滴线（向中心射入）
    for (let i = 0; i < 26; i++) {
      const ang = (i / 26) * Math.PI * 2 + (hash(i * 13 + 5) - 0.5) * 0.16;
      const ca = Math.cos(ang), sa = Math.sin(ang);
      const re = (ax * by) / Math.sqrt(by * by * ca * ca + ax * ax * sa * sa);
      const rr = re + 40 + hash(i * 17 + 6) * 150 + ((t * 260 + i * 47) % 130);
      const len = 28 + hash(i * 19 + 7) * 46;
      const ww = 2.2 + hash(i * 21 + 8) * 2.6;
      const px = -sa, py = ca;
      const x0 = cx + ca * rr, y0 = cy + sa * rr;
      const x1 = cx + ca * (rr + len), y1 = cy + sa * (rr + len);
      g.fillStyle = 'rgba(255,250,235,' + (0.55 * ramp).toFixed(3) + ')';
      g.beginPath();
      g.moveTo(x0, y0);
      g.lineTo(x1 + px * ww, y1 + py * ww);
      g.lineTo(x1 - px * ww, y1 - py * ww);
      g.closePath(); g.fill();
    }
    g.restore();
  }

  function drawGoldWord(w) {
    const fs = Math.round(w.size * w.sc * uiScale);
    if (fs < 4) return;
    u.save();
    u.translate(w.x * uiScale, w.y * uiScale);
    u.rotate(w.r);
    u.font = '900 ' + fs + 'px "PingFang SC","Hiragino Sans GB","Microsoft YaHei",system-ui,sans-serif';
    u.textAlign = 'center'; u.textBaseline = 'middle';
    const tw = u.measureText(w.txt).width;
    const padX = fs * 0.44, padY = fs * 0.32;
    const bw = tw + padX * 2, bh = fs + padY * 2, rad = bh * 0.46;
    // 外圈深色衬边（压住背景，远看更跳）
    u.fillStyle = '#3a1700';
    rrect(u, -bw / 2 - fs * 0.09, -bh / 2 - fs * 0.09, bw + fs * 0.18, bh + fs * 0.18, rad + fs * 0.09); u.fill();
    // 金色牌匾
    u.shadowColor = 'rgba(255,160,20,.85)'; u.shadowBlur = fs * 0.62;
    const lg = u.createLinearGradient(0, -bh / 2, 0, bh / 2);
    lg.addColorStop(0, '#fffbe0'); lg.addColorStop(0.4, '#ffd960'); lg.addColorStop(0.78, '#f5a623'); lg.addColorStop(1, '#d07c0e');
    u.fillStyle = lg;
    rrect(u, -bw / 2, -bh / 2, bw, bh, rad); u.fill();
    u.shadowBlur = 0; u.shadowColor = 'transparent';
    // 高光斜带
    u.save(); rrect(u, -bw / 2, -bh / 2, bw, bh, rad); u.clip();
    u.globalAlpha = 0.34; u.fillStyle = '#ffffff';
    u.beginPath();
    u.moveTo(-bw * 0.34, -bh * 0.55); u.lineTo(-bw * 0.12, -bh * 0.55);
    u.lineTo(-bw * 0.24, bh * 0.55); u.lineTo(-bw * 0.46, bh * 0.55);
    u.closePath(); u.fill();
    u.restore();
    // 描边 + 内圈亮线
    u.lineWidth = Math.max(1.5, fs * 0.09); u.strokeStyle = '#8a4a00';
    rrect(u, -bw / 2, -bh / 2, bw, bh, rad); u.stroke();
    u.lineWidth = Math.max(1, fs * 0.05); u.strokeStyle = 'rgba(255,255,235,.92)';
    rrect(u, -bw / 2 + fs * 0.12, -bh / 2 + fs * 0.11, bw - fs * 0.24, bh - fs * 0.22, rad * 0.78); u.stroke();
    // 字：亮描边 + 深棕字
    u.lineJoin = 'round';
    u.lineWidth = Math.max(1.5, fs * 0.11); u.strokeStyle = '#fff3c4';
    u.strokeText(w.txt, 0, fs * 0.05);
    u.fillStyle = '#5c2700';
    u.fillText(w.txt, 0, fs * 0.05);
    u.restore();
  }

// 弧形金色大字 v4：2027 艺术数字、“7”超大、紧凑大号、大弧度；好词大字密铺满屏
  function arcY(x) {
    const dx = x - W * 0.5, R = 260;
    if (Math.abs(dx) >= R) return 99999;
    return H * 0.415 + R - Math.sqrt(R * R - dx * dx);
  }
  function inTitleBand(x, y) { return Math.abs(y - arcY(x)) < 48; }
  function inPlaneZone(x, y) {
    if (Math.hypot(x - 359, y - 239) < 58) return true;
    if (Math.hypot(x - 126, y - 472) < 58) return true;
    return Math.hypot(x - 240, y - 358) < 40;
  }

  // 弧形金色大字：居中大拱弧形排布，2027 艺术斜体数字+超大“7”，逐字从中间向两侧弹出，盖过飞机
  function drawArcTitle(t) {
    const d = t - FLY_T.title;
    if (d < 0) return;
    const text = FLY_LINE, n = text.length;
    const cx = W * 0.5, apex = H * 0.415, R = 260, FS = 38;
    const cyc = apex + R;
    const adv = [], fsz = [], sty = [];
    for (let i = 0; i < n; i++) {
      const ch = text[i];
      if (ch >= '0' && ch <= '9') {
        if (ch === '7') { adv.push(FS * 1.04); fsz.push(FS * 1.5); sty.push('seven'); }
        else { adv.push(FS * 0.66); fsz.push(FS * 1.16); sty.push('digit'); }
      } else if (ch === '！') { adv.push(FS * 0.9); fsz.push(FS * 1.0); sty.push('cn'); }
      else { adv.push(FS * 1.0); fsz.push(FS * 1.0); sty.push('cn'); }
    }
    let total = 0; for (const a of adv) total += a;
    let cur = -total / 2;
    const offs = [];
    for (let i = 0; i < n; i++) { offs.push(cur + adv[i] / 2); cur += adv[i]; }

    const fade = Math.min(1, d / 0.25);
    const glow = u.createRadialGradient(cx * uiScale, (apex + 34) * uiScale, 0, cx * uiScale, (apex + 34) * uiScale, 300 * uiScale);
    glow.addColorStop(0, 'rgba(6,3,18,' + (0.55 * fade).toFixed(3) + ')');
    glow.addColorStop(0.6, 'rgba(6,3,18,' + (0.32 * fade).toFixed(3) + ')');
    glow.addColorStop(1, 'rgba(6,3,18,0)');
    u.save();
    u.fillStyle = glow;
    u.fillRect(0, 0, ui.width, ui.height);
    u.textAlign = 'center'; u.textBaseline = 'middle';
    u.lineJoin = 'round';
    for (let i = 0; i < n; i++) {
      const ch = text[i], f = fsz[i], st = sty[i];
      const order = Math.abs(i - (n - 1) / 2);
      const dt0 = d - order * 0.038;
      if (dt0 < 0) continue;
      const k = Math.min(1, dt0 / 0.26);
      const pop = 1 + 0.6 * (1 - k) * Math.sin(k * Math.PI * 0.9) + (1 - k) * 0.35;
      const phi = offs[i] / R;
      let px = cx + R * Math.sin(phi);
      let py = cyc - R * Math.cos(phi) + Math.sin(t * 4.2 + i * 0.7) * 1.6;
      let rot = phi;
      if (st === 'seven') { rot += 0.09; py -= 5; }
      else if (st === 'digit') { rot += 0.05; }
      u.save();
      u.translate(px * uiScale, py * uiScale);
      u.rotate(rot);
      let sc2 = pop;
      if (st === 'seven') sc2 *= 1 + 0.055 * Math.sin(t * 6.2);
      u.scale(sc2, sc2);
      if (k < 1) u.globalAlpha = Math.min(1, 0.3 + k * 2);
      const fpx = Math.round(f * uiScale);
      const fam = (st === 'cn') ? '"PingFang SC","Hiragino Sans GB","Microsoft YaHei",system-ui,sans-serif' : '"Arial Black","Impact","Arial",system-ui,sans-serif';
      u.font = (st === 'cn' ? '900 ' : 'italic 900 ') + fpx + 'px ' + fam;
      // 白闪爆点
      if (k < 0.4) {
        u.save();
        u.globalCompositeOperation = 'lighter';
        u.fillStyle = 'rgba(255,248,214,' + (0.85 * (1 - k / 0.4)).toFixed(3) + ')';
        u.beginPath(); u.arc(0, 0, fpx * (0.45 + k), 0, Math.PI * 2); u.fill();
        u.restore();
      }
      // “7”身后星芒爆闪
      if (st === 'seven') {
        u.save();
        u.globalCompositeOperation = 'lighter';
        const ray = u.createRadialGradient(0, 0, 0, 0, 0, fpx * 1.0);
        ray.addColorStop(0, 'rgba(255,240,170,.72)'); ray.addColorStop(1, 'rgba(255,140,20,0)');
        u.fillStyle = ray; u.beginPath(); u.arc(0, 0, fpx * 1.0, 0, 6.283); u.fill();
        u.strokeStyle = 'rgba(255,246,200,.85)'; u.lineWidth = Math.max(1.5, fpx * 0.05);
        for (let q = 0; q < 8; q++) {
          const a2 = q * Math.PI / 4 + 0.35 + Math.sin(t * 5 + q) * 0.08;
          const l1 = fpx * (q % 2 ? 0.66 : 0.98);
          u.beginPath(); u.moveTo(Math.cos(a2) * fpx * 0.36, Math.sin(a2) * fpx * 0.36); u.lineTo(Math.cos(a2) * l1, Math.sin(a2) * l1); u.stroke();
        }
        u.restore();
      }
      // 外发光 + 深色粗描边
      u.shadowColor = st === 'cn' ? 'rgba(255,170,30,.95)' : 'rgba(255,110,20,.95)'; u.shadowBlur = fpx * 0.45;
      u.lineWidth = fpx * 0.28; u.strokeStyle = st === 'cn' ? '#3d1500' : '#4a0d00';
      u.strokeText(ch, 0, 0);
      u.shadowBlur = 0; u.shadowColor = 'transparent';
      // 亮内描边
      u.lineWidth = fpx * 0.12; u.strokeStyle = st === 'cn' ? '#fff6d2' : '#fff1cf';
      u.strokeText(ch, 0, 0);
      // 渐变填充
      const lg = u.createLinearGradient(0, -fpx * 0.5, 0, fpx * 0.5);
      if (st === 'cn') { lg.addColorStop(0, '#fffde8'); lg.addColorStop(0.42, '#ffe27a'); lg.addColorStop(0.75, '#ffb52e'); lg.addColorStop(1, '#ff7a12'); }
      else { lg.addColorStop(0, '#fffbe0'); lg.addColorStop(0.34, '#ffd83a'); lg.addColorStop(0.66, '#ff8a1e'); lg.addColorStop(1, '#e0301a'); }
      u.fillStyle = lg;
      u.fillText(ch, 0, 0);
      u.restore();
    }
    u.restore();
  }

  function drawFly(dt) {
    const F = fly; if (!F) return;
    const t = F.t;
    g.setTransform(1, 0, 0, 1, 0, 0);
    g.globalAlpha = 1;
    g.globalCompositeOperation = 'source-over';
    const shx = (Math.random() - 0.5) * S.shake * 0.9, shy = (Math.random() - 0.5) * S.shake * 0.9;
    g.save();
    g.translate(shx, shy);

    const bg = g.createLinearGradient(0, 0, 0, H);
    bg.addColorStop(0, '#0a0628'); bg.addColorStop(0.55, '#050310'); bg.addColorStop(1, '#0c0622');
    g.fillStyle = bg; g.fillRect(-24, -24, W + 48, H + 48);

    drawMangaLines(t);

    // 敌机
    g.imageSmoothingEnabled = false;
    for (const eo of F.foes) {
      if (eo.dead) continue;
      const spr = SPR[eo.key] || SPR.grunt;
      const wq = (spr.artW + spr.pad * 2) * eo.sc, hq = (spr.artH + spr.pad * 2) * eo.sc;
      g.drawImage(spr, Math.round(eo.x - wq / 2), Math.round(eo.y - hq / 2), Math.round(wq), Math.round(hq));
    }

    // 冲击环 / 白热爆核
    g.save();
    g.globalCompositeOperation = 'lighter';
    for (const r of rings) {
      if (r.life <= 0) continue;
      if (r.core) {
        g.globalAlpha = Math.max(0, r.life) * 0.85;
        g.fillStyle = r.col;
        g.beginPath(); g.arc(Math.round(r.x), Math.round(r.y), Math.max(1, r.r), 0, Math.PI * 2); g.fill();
        continue;
      }
      g.globalAlpha = Math.max(0, r.life) * (r.w ? 0.95 : 0.85);
      g.strokeStyle = r.col; g.lineWidth = r.w || 2;
      g.beginPath(); g.arc(Math.round(r.x), Math.round(r.y), r.r, 0, Math.PI * 2); g.stroke();
      if (r.w && r.w > 2) {
        g.globalAlpha *= 0.4; g.lineWidth = 1;
        g.beginPath(); g.arc(Math.round(r.x), Math.round(r.y), r.r * 0.62, 0, Math.PI * 2); g.stroke();
      }
    }
    g.restore();
    g.globalAlpha = 1;

    // 粒子（碎片 / 烟尘 / 星芒）
    for (const p of parts) {
      if (p.life <= 0) continue;
      g.fillStyle = p.col;
      if (p.ray) {
        const L = Math.max(1, Math.round(p.ray * (0.25 + p.life * 0.75)));
        g.globalAlpha = Math.min(1, p.life * 1.5);
        g.fillRect(Math.round(p.x - L), Math.round(p.y), L * 2 + 1, 2);
        g.fillRect(Math.round(p.x), Math.round(p.y - L), 2, L * 2 + 1);
        g.globalAlpha *= 0.5;
        g.fillRect(Math.round(p.x - L * 0.5), Math.round(p.y), L + 1, 1);
        g.fillRect(Math.round(p.x), Math.round(p.y - L * 0.5), 1, L + 1);
        continue;
      }
      if (p.smoke) {
        g.globalAlpha = Math.max(0, p.life * 0.55);
        const s = Math.max(2, Math.round(p.sz * (1.35 - p.life * 0.55)));
        g.fillRect(Math.round(p.x - s / 2), Math.round(p.y - s / 2), s, s);
        continue;
      }
      const s = Math.max(1, Math.round(p.sz ? p.sz * (0.4 + p.life * 0.6) : p.life * (p.big ? 6 : 4)));
      g.globalAlpha = Math.min(1, p.life * 1.5);
      g.fillRect(Math.round(p.x - s / 2), Math.round(p.y - s / 2), s, s);
      if (p.glow && p.life > 0.4) {
        g.globalAlpha *= 0.35;
        g.fillRect(Math.round(p.x - s), Math.round(p.y), s * 2 + 1, Math.max(1, Math.round(s * 0.4)));
        g.fillRect(Math.round(p.x - 1), Math.round(p.y - s), 3, s * 2 + 1);
      }
    }
    g.globalAlpha = 1;

    // 主体飞机（居中、斜向上 45°、定格蓄力放大）
    {
      const spr = SPR.playerSide;
      const dw = (spr.artW + spr.pad * 2) * F.sc, dh = (spr.artH + spr.pad * 2) * F.sc;
      g.save();
      g.translate(Math.round(F.x), Math.round(F.y));
      g.rotate(F.ang);
      drawFlyFlame(F);
      g.drawImage(spr, -dw / 2, -dh / 2, dw, dh);
      g.restore();
    }

    g.restore();

    // 白闪
    if (F.flash > 0.01) {
      g.fillStyle = 'rgba(255,248,232,' + Math.min(0.62, F.flash * 0.7).toFixed(3) + ')';
      g.fillRect(0, 0, W, H);
    }

    // ---------- UI 文字层 ----------
    u.clearRect(0, 0, ui.width, ui.height);

    // 敌机坏词标签
    for (const eo of F.foes) {
      if (eo.dead) continue;
      if (inCenterZone(eo.x, eo.y, 138, 92)) continue;
      const col = eo.elite ? '#ffb36b' : (eo.key === 'thief' || eo.key === 'snore' || eo.key === 'drill' ? '#c9a4ff' : '#ff8ea6');
      uiText(eo.word, clamp(eo.x, 34, W - 34), eo.y + eo.hq / 2 + 8, 10.5, col, 'center', 800);
    }

    // 金色好词（大字铺满，避让中央椭圆）
    for (const w of F.gwords) { if (inPlaneZone(w.x, w.y) || inTitleBand(w.x, w.y)) continue; drawGoldWord(w); }

    // 弧形金色祝福大字（盖过飞机，居中拱形）
    drawArcTitle(t);

    // 跳过提示
    if (!F.done) {
      u.globalAlpha = 0.42 + 0.22 * Math.sin(t * 4.2);
      u.font = '600 ' + Math.round(9 * uiScale) + 'px "PingFang SC","Microsoft YaHei",system-ui,sans-serif';
      u.fillStyle = '#b9c6ff'; u.textAlign = 'right'; u.textBaseline = 'middle';
      u.fillText('轻触跳过', (W - 12) * uiScale, (H - 16) * uiScale);
      u.globalAlpha = 1;
    }
  }

  function endRun(win) {`;
rep('  function endRun(win) {', FLY);
rep("    if (S.stage >= STAGES.length - 1) { endRun(true); return; }", "    if (S.stage >= STAGES.length - 1) { startFlyaway(); return; }");
rep("    if (S.mode !== 'play') return;", "    if (S.mode === 'fly') { updateFly(dt); return; }\n    if (S.mode !== 'play') return;");
rep('  function draw(dt) {\n    g.setTransform(1, 0, 0, 1, 0, 0);', "  function draw(dt) {\n    if (S.mode === 'fly') { drawFly(dt); return; }\n    g.setTransform(1, 0, 0, 1, 0, 0);");
rep('  function drawUI() {\n    u.clearRect(0, 0, ui.width, ui.height);', "  function drawUI() {\n    if (S.mode === 'fly') return;\n    u.clearRect(0, 0, ui.width, ui.height);");
rep("    if (el.closest && el.closest('.ico,.ov')) return;", "    if (el.closest && el.closest('.ico,.ov')) return;\n    if (S.mode === 'fly') { endFly(); return; }");
rep(`    bossShot() { tone(250, 0.26, 'sawtooth', 0.05, 72); noise(0.2, 0.1, 500); }
  };`,
`    bossShot() { tone(250, 0.26, 'sawtooth', 0.05, 72); noise(0.2, 0.1, 500); },
    flyWave() { noise(0.6, 0.2, 300); tone(70, 0.75, 'sawtooth', 0.09, 28); tone(240, 0.55, 'sawtooth', 0.05, 1800); tone(1400, 0.4, 'triangle', 0.045, 2600); },
    flutter() {
      const p = 0.86 + Math.random() * 0.34;
      noise(0.035, 0.055, 1900 * p); tone(1350 * p, 0.028, 'triangle', 0.012, 1900 * p);
      setTimeout(() => { noise(0.032, 0.045, 2500 * p); tone(1650 * p, 0.026, 'triangle', 0.01, 2200 * p); }, 42);
    },
    whoosh() { noise(1.1, 0.2, 650); noise(0.8, 0.15, 240); tone(180, 1.0, 'sawtooth', 0.045, 1900); tone(900, 0.5, 'triangle', 0.03, 2600); },
    stamp() { tone(92, 0.55, 'sawtooth', 0.09, 40); noise(0.32, 0.18, 320); tone(660, 0.14, 'triangle', 0.034, 990); tone(1320, 0.22, 'triangle', 0.02, 1760); }
  };`);
rep("  function show(id) { $(id).classList.remove('hidden'); }\n  function hide(id) { $(id).classList.add('hidden'); }",
  "  function show(id) { const e = $(id); if (e) e.classList.remove('hidden'); }\n  function hide(id) { const e = $(id); if (e) e.classList.add('hidden'); }");rep('  window.__art = SPR;', `  window.__art = SPR;
  if (/[?&]rage=1/.test(location.search)) {
    startGame();
    const v = parseFloat((location.search.match(/[?&]v=([\\d.]+)/) || [])[1] || '0.64');
    S.rage = Math.max(0, Math.min(1, v)) * 100;
    if (/[?&]on=1/.test(location.search)) S.rageT = 4.2;
    const mv0 = document.getElementById('menu'); if (mv0) mv0.style.display = 'none';
    const bn0 = document.getElementById('banner'); if (bn0) bn0.style.display = 'none';
  }
  if (/[?&]fly=1/.test(location.search)) {
    startGame(); startFlyaway();
    const mv = document.getElementById('menu'); if (mv) mv.style.display = 'none';
    const bn = document.getElementById('banner'); if (bn) bn.style.display = 'none';
    const tm = parseFloat((location.search.match(/[?&]t=([\\d.]+)/) || [])[1]);
    if (tm > 0) { const st = 1 / 60; for (let i = 0, n = Math.round(tm * 60); i < n; i++) updateFly(st); }
    if (/[?&]still=1/.test(location.search)) fly.still = true;
  }`);

/* ---------- 3. 液体 + 火焰暴走 ---------- */
rep('<button id="rageBtn"><span class="fill"></span><span class="lab">暴走</span></button>',
  '<button id="rageBtn"><canvas id="rageLv"></canvas><span class="lab">暴走</span></button>');

rep('    overflow:hidden;cursor:pointer;opacity:.66;', '    overflow:visible;cursor:pointer;opacity:.66;');
rep("  #rageBtn .lab{position:relative;z-index:2;text-shadow:0 1px 3px rgba(0,0,0,.7)}",
  "  #rageBtn .lab{position:relative;z-index:3;color:#eaf6ff;text-shadow:0 1px 4px rgba(0,0,0,.92),0 0 10px rgba(0,10,30,.9)}\n  #rageBtn.on .lab{font-size:15px;letter-spacing:0;color:#fff6dd}");
rep("  #rageBtn .fill{",
  `  #rageBtn.lvOn{background:radial-gradient(circle at 50% 42%,#2a1a05,#150c02)!important;border-color:#ffd166!important;color:#ffe9a8!important}
  #rageLv{position:absolute;left:-25%;top:-25%;width:150%;height:150%;pointer-events:none}
  #rageBtn .fill{`);

rep("  #rageBtn.ready{\n    opacity:1;color:#2b1200;border-color:#ffe9a8;\n    background:radial-gradient(circle at 50% 32%,#fff6d4,#ffc44d 58%,#ff8a1f);",
  "  #rageBtn.ready{\n    opacity:1;color:#ffe9a8;border-color:#ffe9a8;\n    background:radial-gradient(circle at 50% 42%,#2a1a05,#150c02);");
rep("  #rageBtn.on{\n    opacity:1;color:#3a1200;border-color:#ffd166;\n    background:radial-gradient(circle at 50% 32%,#ffe6a8,#ff9b3d 55%,#e8461a);",
  "  #rageBtn.on{\n    opacity:1;color:#fff1c8;border-color:#ffd166;\n    background:radial-gradient(circle at 50% 42%,#2b1004,#170602);");

// 暴走态震颤加强：更快更猛的位移+旋转+缩放
rep("    animation:rageShake .26s linear infinite", "    animation:rageShake .18s linear infinite");
rep("  @keyframes rageShake{\n    0%,100%{transform:translate(0,0) scale(1.03)}\n    25%{transform:translate(-1.5px,1px) scale(1.06)}\n    50%{transform:translate(1.5px,-1px) scale(1.03)}\n    75%{transform:translate(-1px,-1.5px) scale(1.06)}\n  }",
  "  @keyframes rageShake{\n    0%,100%{transform:translate(0,0) rotate(0deg) scale(1.04)}\n    20%{transform:translate(-2.8px,2px) rotate(-2.4deg) scale(1.09)}\n    40%{transform:translate(2.6px,-2.2px) rotate(2.2deg) scale(1.05)}\n    60%{transform:translate(-2px,-1.8px) rotate(-1.6deg) scale(1.11)}\n    80%{transform:translate(2.4px,1.6px) rotate(2deg) scale(1.06)}\n  }");

rep("rageRefs = { btn: b, halo: h, lab: b.querySelector('.lab'), fill: b.querySelector('.fill') };",
  "rageRefs = { btn: b, halo: h, lab: b.querySelector('.lab') };");
rep("      R.fill.style.height = (on ? 100 : S.rage) + '%';\n", '');

const LV = `  // ---------- 暴走按钮：液体波浪充能 → 满能整球烈焰（全部画在球内） ----------
  let lvCv = null, lvCtx = null, lvT = 0, lvBurst = -1, lvHotPrev = false;
  const LV_R = 33, LV_C = 50;
  function initLv() {
    if (lvCv) return;
    const b = document.getElementById('rageBtn'); if (!b) return;
    const c = document.getElementById('rageLv'); if (!c) return;
    const px = Math.max(60, Math.round((b.clientWidth || 74) * 1.5 * Math.min(2, window.devicePixelRatio || 1)));
    c.width = px; c.height = px;
    lvCtx = c.getContext('2d');
    lvCtx.setTransform(px / 100, 0, 0, px / 100, 0, 0);
    lvCv = c;
  }

  // 球内像素烈焰：一整团火，从球底弧线往上烧、随左右圆弧自然收窄，色带也沿球弧弯曲
  function pxFireBall(ctx, cx, cy, R, t, heat) {
    const cell = 2.2;
    const N = Math.ceil((R * 2) / cell) + 1;
    const x0 = cx - (N * cell) / 2;
    const y0 = cy - R;
    const pal = ['#fffbe6', '#ffe57a', '#ffa82b', '#f2530c', '#9c1c04'];
    for (let j = 0; j < N; j++) {
      const py = y0 + j * cell;
      for (let i = 0; i < N; i++) {
        const px = x0 + i * cell;
        const qx = px + cell * 0.5 - cx, qy = py + cell * 0.5 - cy;
        if (qx * qx + qy * qy > (R - 0.4) * (R - 0.4)) continue;
        const u = qx / R;
        const colH = 2 * R * Math.sqrt(Math.max(0, 1 - u * u));
        const rel = (colH * 0.5 - qy) / colH;
        const fl = Math.sin(u * 4.3 + t * 6.4) * 0.12
                 + Math.sin(u * 9.1 - t * 8.8 + 1.3) * 0.08
                 + Math.sin(u * 15.3 + t * 12.7 + 0.6) * 0.05;
        const Hn = heat + fl - Math.abs(u) * 0.06;
        const jit = Math.abs(Math.sin(i * 12.9898 + j * 78.233 + Math.floor(t * 15)) * 43758.5453) % 1;
        const f = 1 - rel / Math.max(0.2, Hn) - jit * 0.06;
        if (f <= 0) continue;
        if (f < 0.07 && jit < 0.5) continue;
        if (f < 0.16 && jit < 0.28) continue;
        ctx.fillStyle = f > 0.90 ? pal[0] : f > 0.72 ? pal[1] : f > 0.48 ? pal[2] : f > 0.25 ? pal[3] : pal[4];
        ctx.fillRect(px, py, cell + 0.4, cell + 0.4);
      }
    }
  }

  function drawRageLv(dt) {
    initLv(); if (!lvCtx) return;
    const btn = document.getElementById('rageBtn');
    if (!btn || btn.style.display === 'none') return;
    if (S.mode !== 'play' && S.mode !== 'pause') return;
    const ctx = lvCtx, T = (lvT += (dt || 0.016));
    const lvl = Math.max(0, Math.min(1, S.rage / 100));
    const on = S.rageT > 0;
    const full = lvl >= 1 && !on;
    const hot = on || full;
    ctx.clearRect(0, 0, 100, 100);
    const lvBottom = LV_C + LV_R;
    const lvTop = hot ? lvBottom - LV_R * 2 : lvBottom - LV_R * 2 * lvl;
    if (!hot) {

    // ===== 液体 =====
    ctx.save();
    ctx.beginPath(); ctx.arc(LV_C, LV_C, LV_R, 0, Math.PI * 2); ctx.clip();
    const bottom = lvBottom;
    const top = lvTop;
    const amp = 3.2 + lvl * 3.4;
    const spd = 2.8 + lvl * 3.6;
    const wave = x => top
      + Math.sin(x * 0.105 + T * spd) * amp * 0.58
      + Math.sin(x * 0.215 - T * spd * 1.5) * amp * 0.32
      + Math.sin(x * 0.052 + T * spd * 0.68) * amp * 0.40;

    const lg = ctx.createLinearGradient(0, top - 4, 0, bottom);
    lg.addColorStop(0, '#d6fdff'); lg.addColorStop(0.36, '#6fe3ff');
    lg.addColorStop(0.74, '#2a9bff'); lg.addColorStop(1, '#17418f');
    ctx.fillStyle = lg;
    ctx.beginPath();
    ctx.moveTo(0, bottom);
    for (let x = 0; x <= 100; x += 2) ctx.lineTo(x, wave(x));
    ctx.lineTo(100, bottom); ctx.closePath(); ctx.fill();

    // 液面亮边（波浪轮廓）
    ctx.strokeStyle = 'rgba(222,252,255,.92)';
    ctx.lineWidth = 1.5;
    ctx.beginPath();
    for (let x = 0; x <= 100; x += 2) { const y = wave(x); if (x === 0) ctx.moveTo(x, y); else ctx.lineTo(x, y); }
    ctx.stroke();

    // 气泡（充能中，越多越快）
    for (let i = 0; i < 5; i++) {
      const ph = (T * (0.32 + lvl * 0.5) + i * 0.21) % 1;
      const bx = LV_C + Math.sin(i * 2.1 + T * 1.3) * (LV_R * 0.68);
      const by = bottom - ph * (bottom - top);
      if (by < top + 2) continue;
      ctx.globalAlpha = 0.5 * (1 - ph);
      ctx.fillStyle = '#e8fdff';
      ctx.beginPath(); ctx.arc(bx, by, 0.9 + (i % 2) * 0.7, 0, Math.PI * 2); ctx.fill();
    }
    ctx.globalAlpha = 1;
    ctx.restore();
    }

    // ===== 满能 / 暴走：整球像素烈焰（全部画在球内，不越出球外）=====
    if (hot) {
      if (lvBurst < 0) lvBurst = T;
      const bt = T - lvBurst;
      const burst = Math.max(0, 1 - bt / (on ? 0.36 : 0.45));
      const heat = (on ? 0.95 : 0.88) + burst * 0.55 + Math.sin(T * 9.3) * 0.03;
      ctx.save();
      ctx.beginPath(); ctx.arc(LV_C, LV_C, LV_R, 0, Math.PI * 2); ctx.clip();
      // 球底暗红余烬
      const bg = ctx.createRadialGradient(LV_C, LV_C + LV_R * 0.3, 2, LV_C, LV_C, LV_R * 1.2);
      bg.addColorStop(0, '#5a0d02'); bg.addColorStop(0.55, '#330700'); bg.addColorStop(1, '#160200');
      ctx.fillStyle = bg;
      ctx.fillRect(0, 0, 100, 100);
      // 整体烈焰：火舌面从球底弧线往上烧，左右随圆弧收窄
      pxFireBall(ctx, LV_C, LV_C, LV_R, T, heat);
      // 球面高光：左上弧光
      ctx.save();
      ctx.globalCompositeOperation = 'lighter';
      const hl = ctx.createRadialGradient(LV_C - LV_R * 0.34, LV_C - LV_R * 0.42, 0, LV_C - LV_R * 0.34, LV_C - LV_R * 0.42, LV_R * 0.8);
      hl.addColorStop(0, 'rgba(255,250,220,' + (0.16 + burst * 0.26).toFixed(3) + ')');
      hl.addColorStop(1, 'rgba(255,180,60,0)');
      ctx.fillStyle = hl;
      ctx.fillRect(0, 0, 100, 100);
      // 爆发白闪（瞬间，仅球内）
      if (burst > 0.02) {
        ctx.globalAlpha = burst * 0.30;
        ctx.fillStyle = '#fff4cc';
        ctx.beginPath(); ctx.arc(LV_C, LV_C, LV_R, 0, Math.PI * 2); ctx.fill();
        ctx.globalAlpha = 1;
      }
      ctx.restore();
      // 球内火星上窜
      for (let i = 0; i < 18; i++) {
        const ph = (T * (1.1 + (i % 5) * 0.25) + i * 0.37) % 1;
        const sx = LV_C + Math.sin(i * 12.9898 + T * 0.6) * LV_R * 0.82;
        const sy = lvBottom - ph * 2 * LV_R;
        const dx = sx - LV_C, dy = sy - LV_C;
        if (dx * dx + dy * dy > (LV_R - 1.5) * (LV_R - 1.5)) continue;
        const sz = Math.max(1, Math.round((1 - ph) * 2.6 + 1.2));
        ctx.globalAlpha = (1 - ph) * 0.9;
        ctx.fillStyle = ph < 0.34 ? '#fffbe2' : ph < 0.66 ? '#ffd257' : '#ff6a14';
        ctx.fillRect(Math.round(sx), Math.round(sy), sz, sz);
      }
      ctx.globalAlpha = 1;
      // 高光闪点（像素星点）
      for (let i = 0; i < 8; i++) {
        const tw = 0.5 + 0.5 * Math.sin(T * (7.3 + (i % 3) * 2.1) + i * 2.4);
        if (tw < 0.55) continue;
        const ang = i * 0.9 + T * 0.35;
        const rad = LV_R * (0.25 + (i % 4) * 0.16);
        const hx = LV_C + Math.cos(ang) * rad, hy = LV_C + Math.sin(ang) * rad * 0.9;
        ctx.globalAlpha = (tw - 0.55) * 1.9;
        ctx.fillStyle = '#fffdf2';
        const hs = 1 + Math.round(tw * 2);
        ctx.fillRect(Math.round(hx), Math.round(hy), hs, hs);
        if (tw > 0.86) {
          ctx.fillRect(Math.round(hx) - 2, Math.round(hy) + Math.floor(hs / 2), 3, 1);
          ctx.fillRect(Math.round(hx) + hs - 1, Math.round(hy) + Math.floor(hs / 2), 3, 1);
        }
      }
      ctx.globalAlpha = 1;
      // 内圈火环
      ctx.strokeStyle = 'rgba(255,226,150,' + (0.55 + 0.35 * Math.sin(T * 12)).toFixed(3) + ')';
      ctx.lineWidth = 1.6;
      ctx.beginPath(); ctx.arc(LV_C, LV_C, LV_R - 1.2, 0, Math.PI * 2); ctx.stroke();
      ctx.restore();

      // ===== 狂暴震动：整颗球高频抖动 + 缩放（'.on' 态由 CSS rageShake 接手）=====
      if (on) {
        btn.style.transform = '';
      } else {
        const sh = 2.0 * (1 + burst * 0.8);
        const jx = (Math.sin(T * 68.3) * 0.62 + Math.sin(T * 101.7 + 1.1) * 0.38) * sh;
        const jy = (Math.sin(T * 59.1 + 0.7) * 0.62 + Math.sin(T * 93.4 + 2.3) * 0.38) * sh;
        const sc = 1 + 0.05 * Math.sin(T * 33.5) + burst * 0.07;
        btn.style.transform = 'translate(' + jx.toFixed(2) + 'px,' + jy.toFixed(2) + 'px) scale(' + sc.toFixed(3) + ')';
      }
    }
    if (!hot) { lvBurst = -1; if (lvHotPrev) btn.style.transform = ''; }
    lvHotPrev = hot;

    btn.classList.toggle('lvOn', full);
  }

  function gainRage(n) {`;
rep('  function gainRage(n) {', LV);

rep('  #rageBtn .fill{\n    position:absolute;left:0;right:0;bottom:0;height:0%;\n    background:linear-gradient(#7ef4ff,#2b8bff);opacity:.45;transition:height .16s linear\n  }\n', '');
rep('  #rageBtn.ready .fill{opacity:0}\n', '');
rep('  #rageBtn.on .fill{background:linear-gradient(#fff6d8,#ffc44d);opacity:.45}\n', '');
rep('    drawUI();', '    drawUI();\n    drawRageLv(dt);');
rep('<div id="boot" style="display:none">BOOT 5.1.1</div>', '<div id="boot" style="display:none">BOOT 5.3.0</div>');

/* ---------- 4. 击杀特效 + 音效打磨 ---------- */
rep("    kill() { noise(0.22, 0.13, 760); tone(200, 0.18, 'sawtooth', 0.04, 60); },",
`    kill(elite) {
      const pt = 0.92 + Math.random() * 0.16;
      noise(0.07, 0.10, 2600 * pt);
      noise(0.24, 0.15, 900 * pt);
      tone(180 * pt, 0.16, 'sawtooth', 0.05, 45);
      tone(95 * pt, 0.22, 'sine', 0.06, 38);
      if (elite) {
        noise(0.42, 0.13, 380);
        tone(70, 0.5, 'sawtooth', 0.07, 26);
        setTimeout(() => tone(520, 0.09, 'triangle', 0.04, 640), 40);
        setTimeout(() => tone(780, 0.1, 'triangle', 0.04, 960), 85);
      }
    },`);

rep("  function ring(x, y, col, r) { rings.push({ x, y, r: r || 4, mr: (r || 4) * 5, life: 1, col }); }",
`  function ring(x, y, col, r) { rings.push({ x, y, r: r || 4, mr: (r || 4) * 5, life: 1, col }); }
  // 击杀爆炸：白热闪核 + 冲击波 + 十字星芒 + 带光碎片 + 烟尘
  function boomFx(x, y, col, s, elite) {
    rings.push({ x, y, r: s * 0.3, mr: s * (elite ? 1.15 : 0.95), life: 1, decay: 5.5, col: '#fff6d6', w: 0, core: 1 });
    rings.push({ x, y, r: s * 0.25, mr: s * (elite ? 3.3 : 2.7), life: 1, col, w: elite ? 3 : 2.4 });
    if (elite) rings.push({ x, y, r: s * 0.1, mr: s * 4.6, life: 1, col: '#ffd166', w: 1.8 });
    parts.push({ x, y, vx: 0, vy: 0, g: 0, life: 1, col: '#fffbe8', ray: s * 2.1, decay: 4.2 });
    parts.push({ x, y, vx: 0, vy: 0, g: 0, life: 0.8, col: '#ffd166', ray: s * 1.25, decay: 4.8 });
    const n = elite ? 26 : 14;
    for (let i = 0; i < n; i++) {
      const a = Math.random() * Math.PI * 2, v = rnd(1.4, 6.4) * (elite ? 1.25 : 1);
      parts.push({ x: x + rnd(-2, 2), y: y + rnd(-2, 2), vx: Math.cos(a) * v, vy: Math.sin(a) * v - 0.5, g: 0.07,
        life: 1, decay: 1.7, col: i % 3 === 0 ? '#fff2c4' : i % 3 === 1 ? '#ffb347' : col,
        big: elite ? 1 : 0.4, sz: rnd(2.4, 4.8), drag: 0.955, glow: i % 3 === 0 });
    }
    for (let i = 0; i < (elite ? 8 : 4); i++) {
      const a = Math.random() * Math.PI * 2, v = rnd(0.3, 1.7);
      parts.push({ x: x + rnd(-3, 3), y: y + rnd(-3, 3), vx: Math.cos(a) * v, vy: Math.sin(a) * v - 0.3, g: -0.012,
        life: 0.9, decay: 1.1, col: 'rgba(86,58,96,.6)', big: 1, sz: rnd(4, 7), drag: 0.93, smoke: 1 });
    }
  }`);

rep("    const col = e.key === 'elite' ? '#ff7a29' : '#ff3b7b';\n    burst(e.x, e.y, col, e.key === 'elite' ? 22 : 14, e.key === 'elite' ? 4.4 : 3.2);\n    ring(e.x, e.y, col, e.key === 'elite' ? 9 : 6);\n    SFX.kill();\n    shake(e.t.pt > 120 ? 6 : 3);",
  "    const elite = e.key === 'elite';\n    const col = elite ? '#ff7a29' : '#ff3b7b';\n    boomFx(e.x, e.y, col, elite ? 15 : 10, elite);\n    SFX.kill(elite);\n    shake(elite ? 8 : (e.t.pt > 120 ? 6 : 4));");

rep("    for (const p of parts) { p.x += p.vx * k; p.y += p.vy * k; p.vy += p.g * k; p.life -= dt * 1.5; }",
  "    for (const p of parts) { p.x += p.vx * k; p.y += p.vy * k; p.vy += p.g * k; if (p.drag) { const d = Math.pow(p.drag, k); p.vx *= d; p.vy *= d; } p.life -= dt * (p.decay || 1.5); }");
rep("    for (const r of rings) { r.r += (r.mr - r.r) * dt * 9 + 0.4; r.life -= dt * 2.2; }",
  "    for (const r of rings) { r.r += (r.mr - r.r) * dt * 9 + 0.4; r.life -= dt * (r.decay || 2.2); }");

rep("    // 粒子\n    for (const p of parts) {\n      if (p.life <= 0) continue;\n      const s = Math.max(1, Math.round(p.life * (p.big ? 6 : 4)));\n      g.fillStyle = p.col;\n      g.globalAlpha = Math.min(1, p.life * 1.4);\n      g.fillRect(Math.round(p.x), Math.round(p.y), s, s);\n    }\n    g.globalAlpha = 1;",
`    // 粒子（碎片 / 烟尘 / 星芒）
    for (const p of parts) {
      if (p.life <= 0) continue;
      g.fillStyle = p.col;
      if (p.ray) {
        const L = Math.max(1, Math.round(p.ray * (0.25 + p.life * 0.75)));
        g.globalAlpha = Math.min(1, p.life * 1.5);
        g.fillRect(Math.round(p.x - L), Math.round(p.y), L * 2 + 1, 2);
        g.fillRect(Math.round(p.x), Math.round(p.y - L), 2, L * 2 + 1);
        g.globalAlpha *= 0.5;
        g.fillRect(Math.round(p.x - L * 0.5), Math.round(p.y), L + 1, 1);
        g.fillRect(Math.round(p.x), Math.round(p.y - L * 0.5), 1, L + 1);
        continue;
      }
      if (p.smoke) {
        g.globalAlpha = Math.max(0, p.life * 0.55);
        const s = Math.max(2, Math.round(p.sz * (1.35 - p.life * 0.55)));
        g.fillRect(Math.round(p.x - s / 2), Math.round(p.y - s / 2), s, s);
        continue;
      }
      const s = Math.max(1, Math.round(p.sz ? p.sz * (0.4 + p.life * 0.6) : p.life * (p.big ? 6 : 4)));
      g.globalAlpha = Math.min(1, p.life * 1.5);
      g.fillRect(Math.round(p.x - s / 2), Math.round(p.y - s / 2), s, s);
      if (p.glow && p.life > 0.4) {
        g.globalAlpha *= 0.35;
        g.fillRect(Math.round(p.x - s), Math.round(p.y), s * 2 + 1, Math.max(1, Math.round(s * 0.4)));
        g.fillRect(Math.round(p.x - 1), Math.round(p.y - s), 3, s * 2 + 1);
      }
    }
    g.globalAlpha = 1;`);

rep("    // 冲击环\n    for (const r of rings) {\n      g.globalAlpha = Math.max(0, r.life) * 0.85;\n      g.strokeStyle = r.col; g.lineWidth = 2;\n      g.beginPath(); g.arc(Math.round(r.x), Math.round(r.y), r.r, 0, Math.PI * 2); g.stroke();\n    }\n    g.globalAlpha = 1;",
`    // 冲击环 / 白热爆核
    g.save();
    g.globalCompositeOperation = 'lighter';
    for (const r of rings) {
      if (r.life <= 0) continue;
      if (r.core) {
        g.globalAlpha = Math.max(0, r.life) * 0.85;
        g.fillStyle = r.col;
        g.beginPath(); g.arc(Math.round(r.x), Math.round(r.y), Math.max(1, r.r), 0, Math.PI * 2); g.fill();
        continue;
      }
      g.globalAlpha = Math.max(0, r.life) * (r.w ? 0.95 : 0.85);
      g.strokeStyle = r.col; g.lineWidth = r.w || 2;
      g.beginPath(); g.arc(Math.round(r.x), Math.round(r.y), r.r, 0, Math.PI * 2); g.stroke();
      if (r.w && r.w > 2) {
        g.globalAlpha *= 0.4; g.lineWidth = 1;
        g.beginPath(); g.arc(Math.round(r.x), Math.round(r.y), r.r * 0.62, 0, Math.PI * 2); g.stroke();
      }
    }
    g.restore();
    g.globalAlpha = 1;`);

fs.writeFileSync(OUT, s, 'utf8');
console.log('OK ' + OUT + ' bytes=' + Buffer.byteLength(s, 'utf8'));
