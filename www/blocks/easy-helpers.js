/* Edit:RiN Easy Block Mode pure helpers, presets, and idiom matchers. */
(function (root, factory) {
  if (typeof module === 'object' && module.exports) {
    module.exports = factory(require('./vendor/acorn.js'), require('./catalogue.js'));
  } else {
    root.EditRinEasyHelpers = factory(root.acorn, root.EditRinBlockCatalogue);
  }
}(typeof self !== 'undefined' ? self : globalThis, function (acorn, catalogue) {
  'use strict';

  const pickLang = (lang, ja, en, zh) => (lang === 'en' ? en : lang === 'zh' ? zh : ja);
  const labelOf = (obj, lang) => typeof obj === 'string' ? obj : (obj && (obj[lang] || obj.en || obj.ja) || '');

  const COLOR_CALL_NAMES = new Set(['fill', 'stroke', 'background', 'color', 'ambientMaterial', 'specularMaterial']);
  const BLEND_OPTIONS = [
    ['ADD', { ja: '光らせる (ADD)', en: 'Glow (ADD)', zh: '发光叠加 (ADD)' }],
    ['BLEND', { ja: '通常 (BLEND)', en: 'Normal (BLEND)', zh: '正常 (BLEND)' }],
    ['SCREEN', { ja: '明るく重ねる (SCREEN)', en: 'Screen', zh: '滤色 (SCREEN)' }],
    ['MULTIPLY', { ja: '濃く重ねる (MULTIPLY)', en: 'Multiply', zh: '正片叠底 (MULTIPLY)' }],
    ['DIFFERENCE', { ja: '色の差 (DIFFERENCE)', en: 'Difference', zh: '差值 (DIFFERENCE)' }]
  ];

  function nodeMap(projection) {
    const map = new Map();
    for (const n of projection?.nodes || []) map.set(n.id, n);
    return map;
  }

  function unwrapParenNode(byId, node) {
    let cur = node;
    while (cur && cur.kind === 'parenthesized' && cur.inputs?.expression) {
      cur = byId.get(cur.inputs.expression);
    }
    return cur || null;
  }

  function numericLiteralValue(byId, node) {
    const n = unwrapParenNode(byId, node);
    if (!n) return null;
    if (n.kind === 'literal' && n.valueType === 'number' && Number.isFinite(Number(n.fields?.value?.value))) {
      return Number(n.fields.value.value);
    }
    if (n.kind === 'unary' && (n.fields?.operator?.value === '-' || n.fields?.operator?.value === '+')) {
      const inner = numericLiteralValue(byId, byId.get(n.inputs?.argument));
      if (inner != null) return n.fields.operator.value === '-' ? -inner : inner;
    }
    return null;
  }

  function rgbToHex(r, g, b) {
    const clamp = v => Math.max(0, Math.min(255, Math.round(Number(v) || 0)));
    return '#' + [clamp(r), clamp(g), clamp(b)].map(x => x.toString(16).padStart(2, '0')).join('');
  }

  function hexToRgb(hex) {
    let h = String(hex || '').trim();
    if (!h.startsWith('#')) h = '#' + h;
    if (/^#[0-9a-f]{3}$/i.test(h)) h = '#' + h.slice(1).split('').map(c => c + c).join('');
    const m = /^#([0-9a-f]{2})([0-9a-f]{2})([0-9a-f]{2})$/i.exec(h);
    return m ? { r: parseInt(m[1], 16), g: parseInt(m[2], 16), b: parseInt(m[3], 16) } : { r: 10, g: 14, b: 26 };
  }

  function validateExpression(raw, sourceType = 'script') {
    const text = String(raw == null ? '' : raw).trim();
    if (!text) return { ok: false, errorCode: 'empty_expression' };
    if (!acorn) return { ok: true, expression: text };
    try {
      const expr = acorn.parseExpressionAt(text, 0, { ecmaVersion: 'latest', sourceType, preserveParens: true });
      if (text.slice(expr.end).trim() !== '') return { ok: false, errorCode: 'invalid_expression' };
      const callProg = acorn.parse('__rin_fn__(' + text + ')', { ecmaVersion: 'latest', sourceType, preserveParens: true });
      const call = callProg.body[0]?.expression;
      if (callProg.body.length !== 1 || call?.type !== 'CallExpression' || call.arguments.length !== 1 || call.arguments[0].type === 'SpreadElement') {
        return { ok: false, errorCode: 'invalid_expression' };
      }
      return { ok: true, expression: text };
    } catch (_) {
      return { ok: false, errorCode: 'invalid_expression' };
    }
  }

  function roleForCallArg(calleeName, argKey, index) {
    if (argKey === 'x' || argKey === 'x1' || argKey === 'x2' || argKey === 'x3' || argKey === 'eyeX' || argKey === 'centerX') return 'x';
    if (argKey === 'y' || argKey === 'y1' || argKey === 'y2' || argKey === 'y3' || argKey === 'eyeY' || argKey === 'centerY') return 'y';
    if (['diameter', 'width', 'height', 'size', 'radius', 'tubeRadius'].includes(argKey)) return 'size';
    if (['angle', 'start', 'stop'].includes(argKey) || /^rotate/.test(calleeName || '')) return 'angle';
    if (argKey === 'weight') return 'weight';
    if (argKey === 'color') return 'color';
    if (argKey === 'text') return 'string';
    if (['fps', 'amount', 'factor', 'brightness', 'shininess'].includes(argKey)) return 'number';
    if (calleeName === 'translate' && index === 0) return 'x';
    if (calleeName === 'translate' && index === 1) return 'y';
    return 'any';
  }

  function formatCapsuleDisplay(raw, role, lang = 'ja') {
    const compact = String(raw == null ? '' : raw).replace(/\s+/g, ' ').trim();
    if (!compact) return '0';
    const noSpace = compact.replace(/\s+/g, '');
    if (noSpace === 'width/2' || noSpace === 'width*0.5') return pickLang(lang, '中央X', 'Center X', '中心X');
    if (noSpace === 'height/2' || noSpace === 'height*0.5') return pickLang(lang, '中央Y', 'Center Y', '中心Y');
    if (noSpace === 'width' || noSpace === 'windowWidth') return pickLang(lang, '画面の幅', 'Canvas W', '画布宽');
    if (noSpace === 'height' || noSpace === 'windowHeight') return pickLang(lang, '画面の高さ', 'Canvas H', '画布高');
    if (noSpace === 'mouseX') return pickLang(lang, '指のX', 'Pointer X', '指针X');
    if (noSpace === 'mouseY') return pickLang(lang, '指のY', 'Pointer Y', '指针Y');
    if (noSpace === 'mouseIsPressed') return pickLang(lang, '押している間', 'While pressed', '按下时');
    if (noSpace === '!mouseIsPressed') return pickLang(lang, '押していない間', 'When not pressed', '未按下时');
    if (noSpace === 'keyIsPressed') return pickLang(lang, 'キー押下中', 'Key held', '按键中');
    if (noSpace === 'PI') return '180° (PI)';
    if (noSpace === 'TWO_PI') return '360° (2π)';
    if (noSpace === 'HALF_PI' || noSpace === 'PI/2') return '90°';
    if (noSpace === 'PI/4') return '45°';
    const randMatch = /^random\(\s*([^,]+?)\s*,\s*([^)]+?)\s*\)$/.exec(compact);
    if (randMatch) return pickLang(lang, `乱数 ${randMatch[1]}〜${randMatch[2]}`, `Rand ${randMatch[1]}–${randMatch[2]}`, `随机 ${randMatch[1]}–${randMatch[2]}`);
    const randOne = /^random\(\s*([^,)]+?)\s*\)$/.exec(compact);
    if (randOne) return pickLang(lang, `乱数 0〜${randOne[1]}`, `Rand 0–${randOne[1]}`, `随机 0–${randOne[1]}`);
    const minScale = /^min\(width,\s*height\)\s*\*\s*([0-9.]+)$/.exec(compact);
    if (minScale) return pickLang(lang, `画面比 ×${minScale[1]}`, `Screen ×${minScale[1]}`, `画面 ×${minScale[1]}`);
    if (/^(?:width\s*\/\s*2\s*\+\s*)?sin\(/.test(compact)) return pickLang(lang, '波の動き ~', 'Wave ~', '波浪 ~');
    if (/^(?:height\s*\/\s*2\s*\+\s*)?cos\(/.test(compact)) return pickLang(lang, '円の動き ~', 'Cosine ~', '余弦 ~');
    if (/^noise\(/.test(compact)) return pickLang(lang, '自然なゆらぎ', 'Smooth noise', '自然噪波');
    if (/^lerp\(/.test(compact)) return pickLang(lang, 'なめらか補間', 'Smooth lerp', '平滑插值');
    if (compact.length > 18) return compact.slice(0, 17) + '…';
    return compact;
  }

  function presetsForRole(role, lang = 'ja', visibleNames = []) {
    const p = (expr, ja, en, zh, group = 'preset') => ({
      expr,
      label: pickLang(lang, ja, en, zh),
      group
    });
    const list = [];
    if (role === 'x') {
      list.push(
        p('width / 2', '画面の中央 (横)', 'Canvas center X', '画面水平中心'),
        p('mouseX', '指・マウスの横位置', 'Pointer X', '手指/鼠标 X'),
        p('width / 2 + sin(frameCount * 0.04) * 120', '左右にゆらゆら揺れる', 'Sway left & right', '左右平滑摆动'),
        p('random(0, width)', 'ランダムな横位置', 'Random X across canvas', '随机横向位置'),
        p('0', '左端 / 原点 (0)', 'Origin (0)', '原点 (0)')
      );
    } else if (role === 'y') {
      list.push(
        p('height / 2', '画面の中央 (縦)', 'Canvas center Y', '画面垂直中心'),
        p('mouseY', '指・マウスの縦位置', 'Pointer Y', '手指/鼠标 Y'),
        p('height / 2 + sin(frameCount * 0.04) * 120', '上下にゆらゆら揺れる', 'Bob up & down', '上下平滑摆动'),
        p('random(0, height)', 'ランダムな縦位置', 'Random Y across canvas', '随机纵向位置'),
        p('0', '上端 / 原点 (0)', 'Origin (0)', '原点 (0)')
      );
    } else if (role === 'size') {
      list.push(
        p('80 + sin(frameCount * 0.05) * 30', '呼吸するように伸縮', 'Breathing pulse', '呼吸般缩放'),
        p('min(width, height) * 0.25', '画面サイズに合わせる (25%)', 'Fit 25% of screen', '适配画面 25%'),
        p('min(width, height) * 0.5', '画面サイズに合わせる (50%)', 'Fit 50% of screen', '适配画面 50%'),
        p('random(16, 72)', 'ランダムな大きさ', 'Random size', '随机大小'),
        p('width', '画面の幅いっぱい', 'Full canvas width', '铺满画布宽度'),
        p('height', '画面の高さいっぱい', 'Full canvas height', '铺满画布高度')
      );
    } else if (role === 'angle') {
      list.push(
        p('frameCount * 0.015', 'ゆっくり回り続ける', 'Spin slowly', '缓慢持续旋转'),
        p('frameCount * 0.05', '速く回り続ける', 'Spin quickly', '快速持续旋转'),
        p('sin(frameCount * 0.04) * 0.5', '振り子のように揺れる', 'Pendulum swing', '钟摆摆动'),
        p('PI / 4', '45° 傾ける', '45 degrees', '旋转 45°'),
        p('HALF_PI', '90° 傾ける', '90 degrees', '旋转 90°')
      );
    } else if (role === 'condition') {
      list.push(
        p('mouseIsPressed', '画面を押している間', 'While screen is pressed', '按住屏幕时'),
        p('!mouseIsPressed', '画面を押していない間', 'When not pressed', '未按屏幕时'),
        p('mouseX > width / 2', '指が画面の右半分にある', 'Pointer is on right half', '指针在右半边'),
        p('mouseY > height / 2', '指が画面の下半分にある', 'Pointer is on lower half', '指针在下半边'),
        p('random() < 0.5', '50% の確率で', '50% random chance', '50% 随机概率'),
        p('frameCount % 30 === 0', '一定のリズムごと (30フレーム)', 'Every 30 frames', '每 30 帧一次')
      );
    } else if (role === 'alpha') {
      list.push(
        p('16', '長い残像 (16)', 'Long trails (16)', '长残影 (16)'),
        p('36', 'ほどよい残像 (36)', 'Medium trails (36)', '适中残影 (36)'),
        p('80', '短い残像 (80)', 'Short trails (80)', '短残影 (80)'),
        p('255', '残像なし (255)', 'No trail / solid (255)', '无残影 (255)')
      );
    } else if (role === 'count') {
      for (const n of [4, 6, 8, 12, 16, 24]) {
        list.push(p(String(n), `${n}`, `${n}`, `${n}`));
      }
    } else {
      list.push(
        p('frameCount * 0.02', '時間とともに増える', 'Time counter', '随时间增加'),
        p('sin(frameCount * 0.05)', '波のリズム (-1〜1)', 'Sine wave (-1 to 1)', '正弦波 (-1～1)'),
        p('noise(frameCount * 0.01)', '自然なゆらぎ (0〜1)', 'Smooth noise (0 to 1)', '平滑噪波 (0～1)'),
        p('random(0, 100)', '乱数 (0〜100)', 'Random (0 to 100)', '随机数 (0～100)')
      );
    }

    const safeVars = (visibleNames || []).filter(name =>
      typeof name === 'string' &&
      !catalogue.EVENT_NAMES.includes(name) &&
      !['preload', 'setup', 'draw'].includes(name)
    );
    for (const v of safeVars.slice(0, 12)) {
      list.push({
        expr: v,
        label: pickLang(lang, `変数: ${v}`, `Var: ${v}`, `变量: ${v}`),
        group: 'variable'
      });
    }
    return list;
  }

  function sliderConfigForRole(role, currentNumeric) {
    const val = Number.isFinite(currentNumeric) ? currentNumeric : 0;
    if (role === 'alpha') return { min: 0, max: 255, step: 1 };
    if (role === 'count') return { min: 1, max: Math.max(36, Math.ceil(Math.abs(val))), step: 1 };
    if (role === 'weight') return { min: 0.5, max: Math.max(30, Math.ceil(Math.abs(val))), step: 0.5 };
    if (role === 'angle') return { min: -6.28, max: 6.28, step: 0.05 };
    if (role === 'speed') return { min: 0, max: Math.max(20, Math.ceil(Math.abs(val))), step: 0.5 };
    if (role === 'x' || role === 'y' || role === 'size') {
      const hi = Math.max(400, Math.ceil(Math.abs(val) * 1.5));
      return { min: role === 'size' ? 0 : -200, max: hi, step: Number.isInteger(val) ? 1 : 0.5 };
    }
    const span = Math.max(100, Math.ceil(Math.abs(val) * 1.5));
    return { min: Math.min(0, val - span), max: val + span, step: Number.isInteger(val) ? 1 : 0.1 };
  }

  function isSimpleCallStmt(byId, stmtNode, calleeName) {
    if (!stmtNode || stmtNode.kind !== 'expression_statement') return null;
    const expr = byId.get(stmtNode.inputs?.expression);
    if (!expr || !['p5_call', 'call'].includes(expr.kind)) return null;
    if (calleeName && expr.calleeName !== calleeName) return null;
    return expr;
  }

  // Match `for (let <v> = 0; <v> < <countExpr>; <v>++) { ... }`
  function matchRepeatFor(byId, forNode) {
    if (!forNode || forNode.kind !== 'for') return null;
    const init = byId.get(forNode.inputs?.init);
    const test = byId.get(forNode.inputs?.test);
    const update = byId.get(forNode.inputs?.update);
    const body = byId.get(forNode.inputs?.body);
    if (!init || !test || !update || !body || body.kind !== 'block') return null;
    if (init.kind !== 'variable_declaration' || init.fields?.kind?.value !== 'let') return null;
    const decls = init.inputs?.declarations || [];
    if (decls.length !== 1) return null;
    const decl = byId.get(decls[0]);
    const nameNode = decl && byId.get(decl.inputs?.name);
    const initVal = decl && byId.get(decl.inputs?.init);
    if (!nameNode || nameNode.kind !== 'identifier' || numericLiteralValue(byId, initVal) !== 0) return null;
    const varName = nameNode.fields?.name?.value;
    if (!varName) return null;
    if (test.kind !== 'binary' || test.fields?.operator?.value !== '<') return null;
    const testLeft = byId.get(test.inputs?.left);
    const testRight = byId.get(test.inputs?.right);
    if (!testLeft || testLeft.kind !== 'identifier' || testLeft.fields?.name?.value !== varName || !testRight) return null;
    const isPlusPlus = update.kind === 'update' && update.fields?.operator?.value === '++' &&
      byId.get(update.inputs?.argument)?.fields?.name?.value === varName;
    const isPlusEqOne = update.kind === 'assignment' && update.fields?.operator?.value === '+=' &&
      byId.get(update.inputs?.left)?.fields?.name?.value === varName &&
      numericLiteralValue(byId, byId.get(update.inputs?.right)) === 1;
    if (!isPlusPlus && !isPlusEqOne) return null;
    return {
      varName,
      countNode: testRight,
      bodyBlock: body,
      bodyIds: body.inputs?.body || []
    };
  }

  // Match `fill("hsl(" + floor((frameCount * <speed> + <offset>) % 360) + ", 85%, 65%)")`
  function matchRainbowCall(byId, callNode) {
    if (!callNode || callNode.kind !== 'p5_call' || !['fill', 'stroke'].includes(callNode.calleeName)) return null;
    const args = callNode.inputs?.args || [];
    if (args.length !== 1) return null;
    const arg = unwrapParenNode(byId, byId.get(args[0]));
    if (!arg) return null;
    const m = /^(['"])hsl\(\1\s*\+\s*floor\(\(\s*frameCount\s*\*\s*(.+?)\s*\+\s*(.+?)\s*\)\s*%\s*360\)\s*\+\s*(['"]),\s*85%,\s*65%\)\4$/.exec(arg.raw.trim());
    if (!m) return null;
    const stripOuterParens = s => {
      const t = s.trim();
      return /^\([^()]+\)$/.test(t) ? t.slice(1, -1).trim() : t;
    };
    return {
      mode: callNode.calleeName,
      argNodeId: arg.id,
      speedRaw: stripOuterParens(m[2]),
      offsetRaw: stripOuterParens(m[3])
    };
  }

  // Match `push(); translate(cx, cy); for (let i = 0; i < count; i++) { rotate(TWO_PI / count); ... } pop();`
  function matchRadialIdiom(byId, listIds, index) {
    if (index + 3 >= listIds.length) return null;
    const s0 = byId.get(listIds[index]);
    const s1 = byId.get(listIds[index + 1]);
    const s2 = byId.get(listIds[index + 2]);
    const s3 = byId.get(listIds[index + 3]);
    const pushCall = isSimpleCallStmt(byId, s0, 'push');
    const transCall = isSimpleCallStmt(byId, s1, 'translate');
    const popCall = isSimpleCallStmt(byId, s3, 'pop');
    if (!pushCall || !transCall || !popCall) return null;
    if ((pushCall.inputs?.args || []).length !== 0 || (popCall.inputs?.args || []).length !== 0) return null;
    const transArgs = transCall.inputs?.args || [];
    if (transArgs.length !== 2) return null;
    const rep = matchRepeatFor(byId, s2);
    if (!rep || rep.bodyIds.length < 1) return null;
    const firstStmt = byId.get(rep.bodyIds[0]);
    const rotCall = isSimpleCallStmt(byId, firstStmt, 'rotate');
    if (!rotCall || (rotCall.inputs?.args || []).length !== 1) return null;
    const rotArg = unwrapParenNode(byId, byId.get(rotCall.inputs.args[0]));
    if (!rotArg || rotArg.kind !== 'binary' || rotArg.fields?.operator?.value !== '/') return null;
    const numLeft = byId.get(rotArg.inputs?.left);
    const denRight = byId.get(rotArg.inputs?.right);
    if (!numLeft || numLeft.raw.trim() !== 'TWO_PI' || !denRight) return null;
    if (unwrapParenNode(byId, denRight).raw.trim() !== unwrapParenNode(byId, rep.countNode).raw.trim()) return null;
    return {
      statementIds: [s0.id, s1.id, s2.id, s3.id],
      cxNode: byId.get(transArgs[0]),
      cyNode: byId.get(transArgs[1]),
      countNode: rep.countNode,
      rotDenomNode: denRight,
      forNode: s2,
      bodyBlock: rep.bodyBlock,
      innerBodyIds: rep.bodyIds.slice(1),
      varName: rep.varName
    };
  }

  // Match `for (let gy = 0; gy < rows; gy++) { for (let gx = 0; gx < cols; gx++) { push(); translate(((gx + 0.5) * width) / cols, ((gy + 0.5) * height) / rows); ... pop(); } }`
  function matchGridIdiom(byId, stmtNode) {
    const outer = matchRepeatFor(byId, stmtNode);
    if (!outer || outer.bodyIds.length !== 1) return null;
    const innerForNode = byId.get(outer.bodyIds[0]);
    const inner = matchRepeatFor(byId, innerForNode);
    if (!inner || inner.bodyIds.length < 3) return null;
    const first = byId.get(inner.bodyIds[0]);
    const second = byId.get(inner.bodyIds[1]);
    const last = byId.get(inner.bodyIds[inner.bodyIds.length - 1]);
    const pushCall = isSimpleCallStmt(byId, first, 'push');
    const transCall = isSimpleCallStmt(byId, second, 'translate');
    const popCall = isSimpleCallStmt(byId, last, 'pop');
    if (!pushCall || !transCall || !popCall) return null;
    const transArgs = transCall.inputs?.args || [];
    if (transArgs.length !== 2) return null;
    const tx = unwrapParenNode(byId, byId.get(transArgs[0]));
    const ty = unwrapParenNode(byId, byId.get(transArgs[1]));
    if (!tx || !ty || tx.kind !== 'binary' || ty.kind !== 'binary' || tx.fields?.operator?.value !== '/' || ty.fields?.operator?.value !== '/') return null;
    const txDenom = byId.get(tx.inputs?.right);
    const tyDenom = byId.get(ty.inputs?.right);
    if (!txDenom || !tyDenom) return null;
    if (unwrapParenNode(byId, txDenom).raw.trim() !== unwrapParenNode(byId, inner.countNode).raw.trim() ||
        unwrapParenNode(byId, tyDenom).raw.trim() !== unwrapParenNode(byId, outer.countNode).raw.trim()) return null;
    return {
      statementIds: [stmtNode.id],
      colsNode: inner.countNode,
      txDenomNode: txDenom,
      rowsNode: outer.countNode,
      tyDenomNode: tyDenom,
      innerForNode,
      innerBodyBlock: inner.bodyBlock,
      innerBodyIds: inner.bodyIds.slice(2, -1),
      gxName: inner.varName,
      gyName: outer.varName
    };
  }

  // Match balanced `push(); ... pop();` in the same statement list
  function matchIsolatePushPop(byId, listIds, index) {
    const startStmt = byId.get(listIds[index]);
    const pushCall = isSimpleCallStmt(byId, startStmt, 'push');
    if (!pushCall || (pushCall.inputs?.args || []).length !== 0) return null;
    let depth = 1;
    for (let j = index + 1; j < listIds.length; j++) {
      const cur = byId.get(listIds[j]);
      if (isSimpleCallStmt(byId, cur, 'push') && (byId.get(cur.inputs.expression).inputs?.args || []).length === 0) {
        depth++;
      } else if (isSimpleCallStmt(byId, cur, 'pop') && (byId.get(cur.inputs.expression).inputs?.args || []).length === 0) {
        depth--;
        if (depth === 0) {
          return {
            pushNode: startStmt,
            popNode: cur,
            endIndex: j,
            innerIds: listIds.slice(index + 1, j),
            statementIds: listIds.slice(index, j + 1)
          };
        }
      }
    }
    return null;
  }

  function hasJumpOut(byId, ids) {
    for (const id of ids) {
      const n = byId.get(id);
      if (n && ['return', 'break', 'continue'].includes(n.kind)) return true;
    }
    return false;
  }

  function shortCodeSummary(raw) {
    const clean = String(raw || '').replace(/\s+/g, ' ').trim();
    return clean.length > 26 ? clean.slice(0, 25) + '…' : clean;
  }

  function parameterKindFromComment(commentText) {
    const t = String(commentText || '');
    if (/@slider\b/.test(t)) return 'slider';
    if (/@color\b/.test(t)) return 'color';
    if (/@toggle\b/.test(t)) return 'toggle';
    if (/@choice\b/.test(t)) return 'choice';
    if (/@xy\b/.test(t)) return 'xy';
    return null;
  }

    return {
      pickLang,
      labelOf,
      COLOR_CALL_NAMES,
      BLEND_OPTIONS,
      nodeMap,
      unwrapParenNode,
      numericLiteralValue,
      rgbToHex,
      hexToRgb,
      validateExpression,
      roleForCallArg,
      formatCapsuleDisplay,
      presetsForRole,
      sliderConfigForRole,
      isSimpleCallStmt,
      matchRepeatFor,
      matchRainbowCall,
      matchRadialIdiom,
      matchGridIdiom,
      matchIsolatePushPop,
      hasJumpOut,
      shortCodeSummary,
      parameterKindFromComment
    };
  }));
