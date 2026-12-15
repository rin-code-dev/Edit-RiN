/* Edit:RiN Easy Block Mode projection, capsule presets, and idiom patches.
   Operates purely on core.js AST projections; sketch.js remains the single source of truth. */
(function (root, factory) {
  if (typeof module === 'object' && module.exports) {
    module.exports = factory(require('./vendor/acorn.js'), require('./core.js'), require('./catalogue.js'), require('./easy-helpers.js'));
  } else {
    root.EditRinEasyBlocks = factory(root.acorn, root.EditRinBlocks, root.EditRinBlockCatalogue, root.EditRinEasyHelpers);
  }
}(typeof self !== 'undefined' ? self : globalThis, function (acorn, core, catalogue, helpers) {
  'use strict';

  const {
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
  } = helpers;

  function buildEasyGraph(projection, options = {}) {
    const lang = options.language || 'ja';
    if (!projection?.ok) return { ok: false, items: new Map(), roots: [] };
    const byId = nodeMap(projection);
    const items = new Map();
    const attachedCommentIds = new Set();
    for (const n of projection.nodes) {
      if (Array.isArray(n.attachedCommentIds)) {
        for (const cid of n.attachedCommentIds) attachedCommentIds.add(cid);
      }
    }

    function register(item) {
      items.set(item.id, item);
      return item;
    }

    function argumentLabel(calleeName, index) {
      const key = catalogue.P5_CALLS[calleeName]?.args?.[index] || String(index);
      const map = {
        width: ['幅', 'W', '宽'],
        height: ['高さ', 'H', '高'],
        diameter: ['大きさ', 'size', '直径'],
        radius: ['半径', 'radius', '半径'],
        tubeRadius: ['太さ', 'tube', '管径'],
        color: ['色', 'color', '颜色'],
        text: ['文字', 'text', '文字'],
        angle: ['角度', 'angle', '角度'],
        size: ['大きさ', 'size', '大小'],
        weight: ['太さ', 'weight', '粗细'],
        factor: ['倍率', 'scale', '倍数'],
        minimum: ['最小', 'min', '最小'],
        maximum: ['最大', 'max', '最大'],
        file: ['素材', 'file', '文件'],
        fps: ['FPS', 'fps', '帧率'],
        brightness: ['明るさ', 'light', '亮度'],
        shininess: ['光沢', 'shine', '光泽'],
        start: ['開始角', 'start', '起始角'],
        stop: ['終了角', 'stop', '结束角'],
        amount: ['強さ', 'amount', '强度'],
        mode: ['種類', 'mode', '模式'],
        x: ['横', 'x', 'X'],
        y: ['縦', 'y', 'Y']
      };
      const row = map[key];
      if (row) return pickLang(lang, row[0], row[1], row[2]);
      return key;
    }

    function projectList(listIds, containerMeta) {
      const out = [];
      let i = 0;
      while (i < listIds.length) {
        const id = listIds[i];
        const node = byId.get(id);
        if (!node) { i++; continue; }

        // 1. Radial arrangement idiom
        const radial = matchRadialIdiom(byId, listIds, i);
        if (radial) {
          const bodyChildren = projectList(radial.innerBodyIds, {
            parentId: radial.bodyBlock.id,
            input: 'body',
            headSkip: 1,
            tailSkip: 0
          });
          out.push(register({
            id: radial.forNode.id,
            primaryNodeId: radial.forNode.id,
            easyKind: 'radial_loop',
            statementNodeIds: radial.statementIds,
            loc: node.loc ? { start: node.loc.start, end: byId.get(radial.statementIds[3])?.loc?.end || node.loc.end } : null,
            start: node.ownedStart ?? node.start,
            end: byId.get(radial.statementIds[3])?.end ?? node.end,
            title: pickLang(lang, '円形に並べる', 'Arrange in circle', '环形排列'),
            colour: '#365f8b',
            visibleNames: radial.forNode.visibleNames || [],
            capsules: [
              { key: 'cx', label: pickLang(lang, '中心X', 'x', '中心X'), raw: radial.cxNode.raw, role: 'x', targetIds: [radial.cxNode.id] },
              { key: 'cy', label: pickLang(lang, '中心Y', 'y', '中心Y'), raw: radial.cyNode.raw, role: 'y', targetIds: [radial.cyNode.id] },
              { key: 'count', label: pickLang(lang, '個数', 'count', '数量'), raw: radial.countNode.raw, role: 'count', targetIds: [radial.countNode.id, radial.rotDenomNode.id] }
            ],
            bodies: {
              body: {
                children: bodyChildren,
                parentId: radial.bodyBlock.id,
                input: 'body',
                headSkip: 1,
                tailSkip: 0
              }
            }
          }));
          i += 4;
          continue;
        }

        // 2. Grid arrangement idiom
        const grid = matchGridIdiom(byId, node);
        if (grid) {
          const bodyChildren = projectList(grid.innerBodyIds, {
            parentId: grid.innerBodyBlock.id,
            input: 'body',
            headSkip: 2,
            tailSkip: 1
          });
          out.push(register({
            id: node.id,
            primaryNodeId: node.id,
            easyKind: 'grid_loop',
            statementNodeIds: grid.statementIds,
            loc: node.loc,
            start: node.ownedStart ?? node.start,
            end: node.end,
            title: pickLang(lang, '縦横に並べる', 'Arrange in grid', '网格排列'),
            colour: '#365f8b',
            visibleNames: grid.innerForNode.visibleNames || [],
            capsules: [
              { key: 'cols', label: pickLang(lang, '横の数', 'cols', '列数'), raw: grid.colsNode.raw, role: 'count', targetIds: [grid.colsNode.id, grid.txDenomNode.id] },
              { key: 'rows', label: pickLang(lang, '縦の数', 'rows', '行数'), raw: grid.rowsNode.raw, role: 'count', targetIds: [grid.rowsNode.id, grid.tyDenomNode.id] }
            ],
            bodies: {
              body: {
                children: bodyChildren,
                parentId: grid.innerBodyBlock.id,
                input: 'body',
                headSkip: 2,
                tailSkip: 1
              }
            }
          }));
          i += 1;
          continue;
        }

        // 3. Balanced push() / pop() isolate block
        const iso = matchIsolatePushPop(byId, listIds, i);
        if (iso && !hasJumpOut(byId, iso.innerIds)) {
          const bodyChildren = projectList(iso.innerIds, {
            parentId: containerMeta.parentId,
            input: containerMeta.input,
            afterNodeId: iso.pushNode.id,
            beforeNodeId: iso.popNode.id
          });
          out.push(register({
            id: iso.pushNode.id,
            primaryNodeId: iso.pushNode.id,
            easyKind: 'isolate_transform',
            statementNodeIds: iso.statementIds,
            loc: iso.pushNode.loc ? { start: iso.pushNode.loc.start, end: iso.popNode.loc?.end || iso.pushNode.loc.end } : null,
            start: iso.pushNode.ownedStart ?? iso.pushNode.start,
            end: iso.popNode.end,
            title: pickLang(lang, '移動・回転の範囲を分ける', 'Isolate transform', '独立变换范围'),
            colour: '#2f6861',
            visibleNames: iso.pushNode.visibleNames || [],
            capsules: [],
            bodies: {
              body: {
                children: bodyChildren,
                parentId: containerMeta.parentId,
                input: containerMeta.input,
                afterNodeId: iso.pushNode.id,
                beforeNodeId: iso.popNode.id
              }
            }
          }));
          i = iso.endIndex + 1;
          continue;
        }

        // Absorb same-line trailing comment (e.g. // @slider...) into a statement
        const nextNode = i + 1 < listIds.length ? byId.get(listIds[i + 1]) : null;
        const hasSameLineComment = nextNode && nextNode.kind === 'comment' &&
          node.kind !== 'comment' && node.loc && nextNode.loc &&
          nextNode.loc.start.line === node.loc.end.line;
        const ownedStmtIds = hasSameLineComment ? [node.id, nextNode.id] : [node.id];
        const step = hasSameLineComment ? 2 : 1;

        // 4. Function declaration
        if (node.kind === 'function') {
          const fnName = node.fields?.name?.value || '';
          const isEvent = !!node.event;
          const evMeta = isEvent ? catalogue.EVENTS.find(e => e.name === fnName) : null;
          let title;
          if (isEvent) {
            const cleanEventTitles = {
              setup: ['最初に一度だけ', 'Once at start', '启动时执行一次'],
              draw: ['毎フレーム描く', 'Every frame', '每一帧绘制'],
              preload: ['先に素材を読み込む', 'Preload assets', '预先加载素材'],
              mousePressed: ['押したとき', 'When pressed', '按下时'],
              mouseReleased: ['離したとき', 'When released', '松开时'],
              mouseDragged: ['押したまま動かしたとき', 'When dragged', '按住拖动时'],
              mouseMoved: ['動かしたとき', 'When moved', '移动时'],
              mouseClicked: ['クリックしたとき', 'When clicked', '点击时'],
              doubleClicked: ['ダブルクリックしたとき', 'When double clicked', '双击时'],
              mouseWheel: ['ホイールを回したとき', 'When wheel scrolls', '滚轮滚动时'],
              touchStarted: ['指が触れたとき', 'When touched', '手指触碰时'],
              touchMoved: ['指を動かしたとき', 'When touch moves', '手指移动时'],
              touchEnded: ['指を離したとき', 'When touch ends', '手指离开时'],
              keyPressed: ['キーを押したとき', 'When key pressed', '按下按键时'],
              keyReleased: ['キーを離したとき', 'When key released', '松开按键时'],
              keyTyped: ['文字キーを入力したとき', 'When key typed', '输入字符时'],
              windowResized: ['画面サイズが変わったとき', 'When window resizes', '画面大小改变时'],
              deviceMoved: ['端末を動かしたとき', 'When device moves', '移动设备时'],
              deviceTurned: ['端末を回したとき', 'When device turns', '转动设备时'],
              deviceShaken: ['端末を振ったとき', 'When device shaken', '摇晃设备时']
            };
            const row = cleanEventTitles[fnName];
            title = row ? pickLang(lang, row[0], row[1], row[2]) : (evMeta ? labelOf(evMeta.label, lang) : fnName);
          } else {
            const paramList = (node.parameters || []).map(p => p.name || '').filter(Boolean).join(', ');
            title = pickLang(lang, `関数 ${fnName}(${paramList})`, `Function ${fnName}(${paramList})`, `函数 ${fnName}(${paramList})`);
          }
          const bodyChildren = projectList(node.inputs?.body || [], {
            parentId: node.id,
            input: 'body',
            headSkip: 0,
            tailSkip: 0
          });
          out.push(register({
            id: node.id,
            primaryNodeId: node.id,
            easyKind: isEvent ? 'event_fn' : 'custom_fn',
            fnName,
            isTopContainer: !containerMeta.parentId,
            statementNodeIds: ownedStmtIds,
            loc: node.loc,
            start: node.ownedStart ?? node.start,
            end: (hasSameLineComment ? nextNode.end : node.end),
            title,
            colour: '#585184',
            visibleNames: node.visibleNames || [],
            capsules: [],
            bodies: {
              body: {
                children: bodyChildren,
                parentId: node.id,
                input: 'body',
                headSkip: 0,
                tailSkip: 0
              }
            }
          }));
          i += step;
          continue;
        }

        // 5. ExpressionStatement (calls, assignments, updates)
        if (node.kind === 'expression_statement') {
          const expr = unwrapParenNode(byId, byId.get(node.inputs?.expression));
          if (expr && (expr.kind === 'p5_call' || (expr.kind === 'call' && typeof expr.calleeName === 'string' && /^[\w$]+(?:\.[\w$]+)*$/.test(expr.calleeName)))) {
            const callee = expr.calleeName;
            const argIds = expr.inputs?.args || [];
            const argNodes = argIds.map(aid => byId.get(aid));

            // 5a. Rainbow style idiom
            const rainbow = matchRainbowCall(byId, expr);
            if (rainbow) {
              out.push(register({
                id: node.id,
                primaryNodeId: expr.id,
                easyKind: 'rainbow_style',
                rainbowMode: rainbow.mode,
                argNodeId: rainbow.argNodeId,
                statementNodeIds: ownedStmtIds,
                loc: node.loc,
                start: node.ownedStart ?? node.start,
                end: hasSameLineComment ? nextNode.end : node.end,
                title: rainbow.mode === 'stroke'
                  ? pickLang(lang, '虹色の線', 'Rainbow stroke', '彩虹描边')
                  : pickLang(lang, '虹色の塗り', 'Rainbow fill', '彩虹填充'),
                colour: '#226b72',
                visibleNames: expr.visibleNames || [],
                capsules: [
                  { key: 'speed', label: pickLang(lang, '速さ', 'speed', '速度'), raw: rainbow.speedRaw, role: 'speed' },
                  { key: 'offset', label: pickLang(lang, 'ずらし', 'shift', '偏移'), raw: rainbow.offsetRaw, role: 'number' }
                ]
              }));
              i += step;
              continue;
            }

            // 5b. Motion-trail background idiom: background(r, g, b, alpha) or background(gray, alpha)
            if (expr.p5 && callee === 'background' && (argNodes.length === 4 || argNodes.length === 2) && argNodes.every(Boolean)) {
              const nums = argNodes.slice(0, argNodes.length - 1).map(n => numericLiteralValue(byId, n));
              if (nums.every(v => v != null)) {
                const hex = nums.length === 3 ? rgbToHex(nums[0], nums[1], nums[2]) : rgbToHex(nums[0], nums[0], nums[0]);
                const alphaNode = argNodes[argNodes.length - 1];
                out.push(register({
                  id: node.id,
                  primaryNodeId: expr.id,
                  callNodeId: expr.id,
                  easyKind: 'trail_bg',
                  colorHex: hex,
                  rgbNodeIds: argNodes.slice(0, argNodes.length - 1).map(n => n.id),
                  statementNodeIds: ownedStmtIds,
                  loc: node.loc,
                  start: node.ownedStart ?? node.start,
                  end: hasSameLineComment ? nextNode.end : node.end,
                  title: pickLang(lang, '残像つきの背景', 'Trail background', '残影背景'),
                  colour: '#226b72',
                  visibleNames: expr.visibleNames || [],
                  capsules: [
                    { key: 'alpha', label: pickLang(lang, '濃さ', 'trail', '浓度'), raw: alphaNode.raw, role: 'alpha', targetIds: [alphaNode.id] }
                  ]
                }));
                i += step;
                continue;
              }
            }

            // 5c. blendMode dropdown block
            if (expr.p5 && callee === 'blendMode' && argNodes.length === 1 && argNodes[0]?.kind === 'identifier') {
              const curMode = argNodes[0].fields?.name?.value || 'BLEND';
              out.push(register({
                id: node.id,
                primaryNodeId: expr.id,
                callNodeId: expr.id,
                modeNodeId: argNodes[0].id,
                blendValue: curMode,
                blendOptions: BLEND_OPTIONS.map(([val, lbl]) => [labelOf(lbl, lang), val]),
                easyKind: 'blend_mode',
                statementNodeIds: ownedStmtIds,
                loc: node.loc,
                start: node.ownedStart ?? node.start,
                end: hasSameLineComment ? nextNode.end : node.end,
                title: pickLang(lang, '色の重なり方', 'Blend mode', '混合模式'),
                colour: '#226b72',
                visibleNames: expr.visibleNames || [],
                capsules: []
              }));
              i += step;
              continue;
            }

            // 5d. Pure color call (background / fill / stroke / ambientMaterial / specularMaterial)
            if (expr.p5 && COLOR_CALL_NAMES.has(callee) && argNodes.length > 0 && argNodes.every(Boolean)) {
              const firstUnwrapped = unwrapParenNode(byId, argNodes[0]);
              const singleHex = argNodes.length === 1 && firstUnwrapped?.kind === 'literal' &&
                firstUnwrapped.valueType === 'string' && /^#(?:[0-9a-f]{3}|[0-9a-f]{6})$/i.test(String(firstUnwrapped.fields?.value?.value || ''));
              const wrappedHex = argNodes.length === 1 && !!expr.colorSwatch;
              const allNums = (argNodes.length === 1 || argNodes.length === 3) ? argNodes.map(n => numericLiteralValue(byId, n)) : null;
              const pureNumericColor = allNums && allNums.every(v => v != null && v >= 0 && v <= 255);
              if (singleHex || wrappedHex || pureNumericColor) {
                let swatch = '#6c5ce7';
                if (singleHex) {
                  const rawHex = String(firstUnwrapped.fields.value.value);
                  swatch = /^#[0-9a-f]{3}$/i.test(rawHex)
                    ? '#' + rawHex.slice(1).split('').map(c => c + c).join('').toLowerCase()
                    : rawHex.toLowerCase();
                } else if (wrappedHex) {
                  swatch = String(expr.colorSwatch).toLowerCase();
                } else if (allNums.length === 1) {
                  swatch = rgbToHex(allNums[0], allNums[0], allNums[0]);
                } else {
                  swatch = rgbToHex(allNums[0], allNums[1], allNums[2]);
                }
                const entry = catalogue.P5_CALLS[callee];
                out.push(register({
                  id: node.id,
                  primaryNodeId: expr.id,
                  callNodeId: expr.id,
                  easyKind: 'color_call',
                  calleeName: callee,
                  colorHex: swatch,
                  hexLiteralNodeId: singleHex ? argNodes[0].id : null,
                  statementNodeIds: ownedStmtIds,
                  loc: node.loc,
                  start: node.ownedStart ?? node.start,
                  end: hasSameLineComment ? nextNode.end : node.end,
                  title: entry ? labelOf(entry.label, lang) : callee,
                  colour: '#226b72',
                  visibleNames: expr.visibleNames || [],
                  capsules: []
                }));
                i += step;
                continue;
              }
            }

            // 5e. General 1-line p5 / helper call statement
            if (argNodes.every(Boolean)) {
              const p5Entry = expr.p5 ? catalogue.P5_CALLS[callee] : null;
              const friendlyCallLabels = {
                'brush.pick': ['ブラシを選ぶ', 'Pick brush', '选择画笔'],
                'brush.stroke': ['ブラシの色', 'Brush color', '画笔颜色'],
                'brush.strokeWeight': ['ブラシの太さ', 'Brush weight', '画笔粗细'],
                'brush.fill': ['水彩の塗り', 'Watercolor fill', '水彩填充'],
                'brush.bleed': ['水彩のにじみ', 'Watercolor bleed', '水彩晕染'],
                'brush.fillBleed': ['水彩のにじみ', 'Watercolor bleed', '水彩晕染'],
                'brush.noFill': ['ブラシ塗りなし', 'No brush fill', '无画笔填充'],
                'brush.line': ['ブラシで線', 'Brush line', '画笔直线'],
                'brush.circle': ['ブラシで円', 'Brush circle', '画笔圆'],
                'brush.rect': ['ブラシで四角', 'Brush rectangle', '画笔矩形'],
                'brush.hatch': ['ハッチング', 'Brush hatch', '排线阴影'],
                'brush.load': ['ブラシを準備', 'Load brushes', '初始化画笔'],
                'Matter.Engine.update': ['物理を進める', 'Step physics', '推进物理'],
                'Matter.Composite.add': ['物理ワールドへ追加', 'Add to physics', '加入物理世界']
              };
              let callTitle;
              if (p5Entry) {
                callTitle = labelOf(p5Entry.label, lang).replace(/\s+[a-zA-Z][\w.]*$/, '');
              } else if (friendlyCallLabels[callee]) {
                const row = friendlyCallLabels[callee];
                callTitle = pickLang(lang, row[0], row[1], row[2]);
              } else if (callee.endsWith('.push')) {
                callTitle = pickLang(lang, `${callee.slice(0, -5)} に追加`, `Add to ${callee.slice(0, -5)}`, `追加到 ${callee.slice(0, -5)}`);
              } else if (callee.endsWith('.play')) {
                callTitle = pickLang(lang, `${callee.slice(0, -5)} を再生`, `Play ${callee.slice(0, -5)}`, `播放 ${callee.slice(0, -5)}`);
              } else if (callee.endsWith('.stop')) {
                callTitle = pickLang(lang, `${callee.slice(0, -5)} を停止`, `Stop ${callee.slice(0, -5)}`, `停止 ${callee.slice(0, -5)}`);
              } else {
                callTitle = callee;
              }
              const specArgs = p5Entry?.args || [];
              const capsules = argNodes.map((argNode, idx) => ({
                key: 'arg_' + idx,
                label: argNodes.length === 1 && !p5Entry ? '' : argumentLabel(callee, idx),
                raw: argNode.raw,
                role: roleForCallArg(callee, specArgs[idx], idx),
                targetIds: [argNode.id]
              }));
              out.push(register({
                id: node.id,
                primaryNodeId: expr.id,
                callNodeId: expr.id,
                calleeName: callee,
                easyKind: 'call_stmt',
                statementNodeIds: ownedStmtIds,
                loc: node.loc,
                start: node.ownedStart ?? node.start,
                end: hasSameLineComment ? nextNode.end : node.end,
                title: callTitle,
                colour: expr.p5 ? '#226b72' : '#4c6860',
                requirements: expr.requirements || null,
                visibleNames: expr.visibleNames || [],
                capsules
              }));
              i += step;
              continue;
            }
          }

          // 5f. Assignment: x = 10; or x += 1;
          if (expr && expr.kind === 'assignment') {
            const left = byId.get(expr.inputs?.left);
            const right = byId.get(expr.inputs?.right);
            const op = expr.fields?.operator?.value || '=';
            if (left && right && ['identifier', 'member'].includes(left.kind) && ['=', '+=', '-=', '*=', '/='].includes(op)) {
              const targetLabel = left.raw.trim();
              const title = op === '='
                ? pickLang(lang, `${targetLabel} を変える`, `Set ${targetLabel}`, `设 ${targetLabel} 为`)
                : op === '+='
                  ? pickLang(lang, `${targetLabel} を増やす`, `Change ${targetLabel} by +`, `${targetLabel} 增加`)
                  : op === '-='
                    ? pickLang(lang, `${targetLabel} を減らす`, `Change ${targetLabel} by −`, `${targetLabel} 减少`)
                    : `${targetLabel} ${op}`;
              out.push(register({
                id: node.id,
                primaryNodeId: expr.id,
                easyKind: 'var_assign',
                statementNodeIds: ownedStmtIds,
                loc: node.loc,
                start: node.ownedStart ?? node.start,
                end: hasSameLineComment ? nextNode.end : node.end,
                title,
                colour: '#824d6e',
                visibleNames: expr.visibleNames || [],
                capsules: [
                  { key: 'value', label: '', raw: right.raw, role: 'number', targetIds: [right.id] }
                ]
              }));
              i += step;
              continue;
            }
          }

          // 5g. Update: x++; or x--;
          if (expr && expr.kind === 'update') {
            const arg = byId.get(expr.inputs?.argument);
            const op = expr.fields?.operator?.value || '++';
            if (arg && ['identifier', 'member'].includes(arg.kind)) {
              const name = arg.raw.trim();
              out.push(register({
                id: node.id,
                primaryNodeId: expr.id,
                easyKind: 'var_update',
                statementNodeIds: ownedStmtIds,
                loc: node.loc,
                start: node.ownedStart ?? node.start,
                end: hasSameLineComment ? nextNode.end : node.end,
                title: op === '++'
                  ? pickLang(lang, `${name} を 1 増やす`, `Increase ${name} by 1`, `${name} 加 1`)
                  : pickLang(lang, `${name} を 1 減らす`, `Decrease ${name} by 1`, `${name} 减 1`),
                colour: '#824d6e',
                visibleNames: expr.visibleNames || [],
                capsules: []
              }));
              i += step;
              continue;
            }
          }
        }

        // 6. Simple VariableDeclaration: let x = 80; / const speed = 2;
        if (node.kind === 'variable_declaration') {
          const declIds = node.inputs?.declarations || [];
          if (declIds.length === 1) {
            const decl = byId.get(declIds[0]);
            const nameNode = decl && byId.get(decl.inputs?.name);
            const initNode = decl && (decl.inputs?.init ? byId.get(decl.inputs.init) : null);
            if (nameNode && nameNode.kind === 'identifier') {
              const varName = nameNode.fields?.name?.value || 'x';
              const declKind = node.fields?.kind?.value || 'let';
              const paramKind = hasSameLineComment ? parameterKindFromComment(nextNode.fields?.text?.value) : null;
              // Skip raw multi-line template literals (like shader GLSL) -> protect them cleanly!
              if (!initNode || (!initNode.kind.startsWith('raw_') && !/\n/.test(initNode.raw))) {
                const prefix = paramKind
                  ? pickLang(lang, 'パラメータ', 'Param', '参数')
                  : declKind === 'const'
                    ? pickLang(lang, '定数', 'Const', '常量')
                    : pickLang(lang, '変数', 'Var', '变量');
                const capsules = [];
                if (nameNode.renameable) {
                  capsules.push({ key: 'name', label: '', raw: varName, role: 'variable_name', renameNodeId: nameNode.id });
                }
                if (initNode) {
                  const unwrappedInit = unwrapParenNode(byId, initNode);
                  const isHex = unwrappedInit?.kind === 'literal' && unwrappedInit.valueType === 'string' &&
                    /^#(?:[0-9a-f]{3}|[0-9a-f]{6})$/i.test(String(unwrappedInit.fields?.value?.value || ''));
                  capsules.push({
                    key: 'init',
                    label: '=',
                    raw: initNode.raw,
                    role: isHex ? 'color_literal' : 'any',
                    hexValue: isHex ? String(unwrappedInit.fields.value.value) : null,
                    targetIds: [isHex ? unwrappedInit.id : initNode.id]
                  });
                }
                out.push(register({
                  id: node.id,
                  primaryNodeId: node.id,
                  easyKind: 'var_decl',
                  varName,
                  renameable: !!nameNode.renameable,
                  statementNodeIds: ownedStmtIds,
                  loc: node.loc,
                  start: node.ownedStart ?? node.start,
                  end: hasSameLineComment ? nextNode.end : node.end,
                  title: nameNode.renameable ? prefix : `${prefix} ${varName}`,
                  colour: '#824d6e',
                  visibleNames: node.visibleNames || [],
                  capsules
                }));
                i += step;
                continue;
              }
            }
          }
        }

        // 7. IfStatement
        if (node.kind === 'if') {
          const testNode = byId.get(node.inputs?.test);
          const consNode = byId.get(node.inputs?.consequent);
          const altNode = node.inputs?.alternate ? byId.get(node.inputs.alternate) : null;
          if (testNode && consNode && consNode.kind === 'block' && (!altNode || altNode.kind === 'block')) {
            const consChildren = projectList(consNode.inputs?.body || [], {
              parentId: consNode.id,
              input: 'body',
              headSkip: 0,
              tailSkip: 0
            });
            const bodies = {
              consequent: {
                children: consChildren,
                parentId: consNode.id,
                input: 'body',
                headSkip: 0,
                tailSkip: 0
              }
            };
            if (altNode) {
              bodies.alternate = {
                children: projectList(altNode.inputs?.body || [], {
                  parentId: altNode.id,
                  input: 'body',
                  headSkip: 0,
                  tailSkip: 0
                }),
                parentId: altNode.id,
                input: 'body',
                headSkip: 0,
                tailSkip: 0
              };
            }
            out.push(register({
              id: node.id,
              primaryNodeId: node.id,
              easyKind: 'if_stmt',
              hasElse: !!altNode,
              statementNodeIds: ownedStmtIds,
              loc: node.loc,
              start: node.ownedStart ?? node.start,
              end: hasSameLineComment ? nextNode.end : node.end,
              title: pickLang(lang, 'もし', 'If', '如果'),
              titleSuffix: pickLang(lang, 'なら', 'then', '则'),
              elseLabel: pickLang(lang, 'そうでなければ', 'Else', '否则'),
              colour: '#365f8b',
              visibleNames: node.visibleNames || [],
              capsules: [
                { key: 'test', label: '', raw: testNode.raw, role: 'condition', targetIds: [testNode.id] }
              ],
              bodies
            }));
            i += step;
            continue;
          }
        }

        // 8. Standard count loop: for (let i = 0; i < N; i++) { ... }
        const rep = matchRepeatFor(byId, node);
        if (rep) {
          const bodyChildren = projectList(rep.bodyIds, {
            parentId: rep.bodyBlock.id,
            input: 'body',
            headSkip: 0,
            tailSkip: 0
          });
          out.push(register({
            id: node.id,
            primaryNodeId: node.id,
            easyKind: 'repeat_count',
            varName: rep.varName,
            statementNodeIds: ownedStmtIds,
            loc: node.loc,
            start: node.ownedStart ?? node.start,
            end: hasSameLineComment ? nextNode.end : node.end,
            title: '',
            titleSuffix: pickLang(lang, `回くり返す (${rep.varName})`, `times (${rep.varName})`, `次循环 (${rep.varName})`),
            colour: '#365f8b',
            visibleNames: rep.bodyBlock.visibleNames || node.visibleNames || [],
            capsules: [
              { key: 'count', label: '', raw: rep.countNode.raw, role: 'count', targetIds: [rep.countNode.id] }
            ],
            bodies: {
              body: {
                children: bodyChildren,
                parentId: rep.bodyBlock.id,
                input: 'body',
                headSkip: 0,
                tailSkip: 0
              }
            }
          }));
          i += step;
          continue;
        }

        // 9. ForOfStatement: for (const item of values) { ... }
        if (node.kind === 'for_of') {
          const leftNode = byId.get(node.inputs?.left);
          const rightNode = byId.get(node.inputs?.right);
          const bodyNode = byId.get(node.inputs?.body);
          if (leftNode && rightNode && bodyNode && bodyNode.kind === 'block') {
            let itemVar = leftNode.raw.replace(/^(?:const|let|var)\s+/, '').trim();
            const bodyChildren = projectList(bodyNode.inputs?.body || [], {
              parentId: bodyNode.id,
              input: 'body',
              headSkip: 0,
              tailSkip: 0
            });
            out.push(register({
              id: node.id,
              primaryNodeId: node.id,
              easyKind: 'for_of_stmt',
              statementNodeIds: ownedStmtIds,
              loc: node.loc,
              start: node.ownedStart ?? node.start,
              end: hasSameLineComment ? nextNode.end : node.end,
              title: pickLang(lang, 'リスト', 'Each in', '遍历'),
              titleSuffix: pickLang(lang, `の各要素 (${itemVar})`, `as ${itemVar}`, `每项 (${itemVar})`),
              colour: '#365f8b',
              visibleNames: bodyNode.visibleNames || [],
              capsules: [
                { key: 'list', label: '', raw: rightNode.raw, role: 'any', targetIds: [rightNode.id] }
              ],
              bodies: {
                body: {
                  children: bodyChildren,
                  parentId: bodyNode.id,
                  input: 'body',
                  headSkip: 0,
                  tailSkip: 0
                }
              }
            }));
            i += step;
            continue;
          }
        }

        // 10. Return statement
        if (node.kind === 'return') {
          const argNode = node.inputs?.argument ? byId.get(node.inputs.argument) : null;
          out.push(register({
            id: node.id,
            primaryNodeId: node.id,
            easyKind: 'return_stmt',
            statementNodeIds: ownedStmtIds,
            loc: node.loc,
            start: node.ownedStart ?? node.start,
            end: hasSameLineComment ? nextNode.end : node.end,
            title: pickLang(lang, '値を返す', 'Return', '返回'),
            colour: '#4c6860',
            visibleNames: node.visibleNames || [],
            capsules: argNode ? [{ key: 'arg', label: '', raw: argNode.raw, role: 'any', targetIds: [argNode.id] }] : []
          }));
          i += step;
          continue;
        }

        // 11. Standalone comment (skip attached @rin comments so they travel silently with their owner)
        if (node.kind === 'comment') {
          if (attachedCommentIds.has(node.id)) {
            i += 1;
            continue;
          }
          out.push(register({
            id: node.id,
            primaryNodeId: node.id,
            easyKind: 'comment_stmt',
            commentNodeId: node.id,
            commentValue: String(node.fields?.text?.value || '').trim(),
            statementNodeIds: [node.id],
            loc: node.loc,
            start: node.start,
            end: node.end,
            title: pickLang(lang, 'メモ', 'Note', '备注'),
            colour: '#586473',
            visibleNames: [],
            capsules: []
          }));
          i += 1;
          continue;
        }

        // 12. Everything else -> Protected 1-line "詳細な処理" block
        out.push(register({
          id: node.id,
          primaryNodeId: node.id,
          easyKind: 'detailed_protected',
          summary: shortCodeSummary(node.raw),
          statementNodeIds: ownedStmtIds,
          loc: node.loc,
          start: node.ownedStart ?? node.start,
          end: hasSameLineComment ? nextNode.end : node.end,
          title: pickLang(lang, '詳細な処理', 'Detailed code', '详细代码'),
          colour: '#6d584b',
          visibleNames: node.visibleNames || [],
          capsules: []
        }));
        i += step;
      }
      return out;
    }

    const topIds = Array.isArray(options?.rootIds) ? options.rootIds : (projection.rootIds || []);
    const topItems = projectList(topIds, {
      parentId: null,
      input: 'root',
      headSkip: 0,
      tailSkip: 0
    });

    // Group contiguous top-level non-function items into clean stacks while keeping functions as standalone cards
    const roots = [];
    let currentStack = null;
    for (const item of topItems) {
      if (item.easyKind === 'event_fn' || item.easyKind === 'custom_fn') {
        currentStack = null;
        roots.push({ kind: 'card', key: 'fn_' + (item.fnName || item.id), items: [item] });
      } else {
        if (!currentStack) {
          currentStack = { kind: 'stack', key: 'top_' + item.id, items: [] };
          roots.push(currentStack);
        }
        currentStack.items.push(item);
      }
    }

    return { ok: true, items, topItems, roots };
  }

  function proposeCapsuleEdit(projection, item, capsuleKey, newValue, options = {}) {
    const sourceType = projection?.sourceType || 'script';
    const capsule = (item?.capsules || []).find(c => c.key === capsuleKey);
    if (!capsule) return { ok: false, errorCode: 'unknown_capsule', error: 'Unknown capsule' };

    if (capsule.role === 'variable_name' && capsule.renameNodeId) {
      return core.proposePatch(projection, {
        type: 'renameBinding',
        id: capsule.renameNodeId,
        name: String(newValue || '').trim()
      });
    }

    if (item.easyKind === 'rainbow_style') {
      const check = validateExpression(newValue, sourceType);
      if (!check.ok) return { ok: false, errorCode: check.errorCode, error: 'Invalid expression' };
      const speedCap = item.capsules.find(c => c.key === 'speed');
      const offsetCap = item.capsules.find(c => c.key === 'offset');
      const nextSpeed = capsuleKey === 'speed' ? check.expression : speedCap.raw;
      const nextOffset = capsuleKey === 'offset' ? check.expression : offsetCap.raw;
      const exprText = '"hsl(" + floor((frameCount * (' + nextSpeed.replace(/^\((.*)\)$/, '$1') + ') + (' + nextOffset.replace(/^\((.*)\)$/, '$1') + ')) % 360) + ", 85%, 65%)"';
      // Keep clean form without extra parens when simple
      const cleanPart = s => /^[A-Za-z0-9_$.]+$/.test(s) || /^[A-Za-z0-9_$.]+\s*\*\s*[A-Za-z0-9_$.]+$/.test(s) ? s : '(' + s + ')';
      const cleanExpr = '"hsl(" + floor((frameCount * ' + cleanPart(nextSpeed) + ' + ' + cleanPart(nextOffset) + ') % 360) + ", 85%, 65%)"';
      return core.proposePatch(projection, {
        type: 'setInput',
        id: item.primaryNodeId,
        input: 'args',
        source: [validateExpression(cleanExpr, sourceType).ok ? cleanExpr : exprText]
      });
    }

    const check = validateExpression(newValue, sourceType);
    if (!check.ok) return { ok: false, errorCode: check.errorCode, error: 'Invalid expression' };
    const byId = nodeMap(projection);
    const isPlainNumber = /^-?(?:\d+\.?\d*|\.\d+)$/.test(check.expression) && Number.isFinite(Number(check.expression));
    const ops = (capsule.targetIds || []).map(targetId => {
      const targetNode = byId.get(targetId);
      if (targetNode && targetNode.kind === 'literal' && targetNode.valueType === 'number' && isPlainNumber && Number(check.expression) >= 0) {
        return { type: 'setField', id: targetId, field: 'value', value: Number(check.expression) };
      }
      const parent = targetNode?.parentId ? byId.get(targetNode.parentId) : null;
      if (parent && ['p5_call', 'call', 'new'].includes(parent.kind) && targetNode.parentInput === 'args' && (capsule.targetIds || []).length === 1) {
        const nextArgs = (parent.inputs?.args || []).map(aid => aid === targetId ? check.expression : (byId.get(aid)?.raw || '0'));
        return { type: 'setInput', id: parent.id, input: 'args', source: nextArgs };
      }
      return {
        type: 'replace',
        id: targetId,
        source: check.expression
      };
    });
    return core.proposePatch(projection, ops);
  }

  function proposeTrailColorEdit(projection, item, hex) {
    const rgb = hexToRgb(hex);
    if (!item || item.easyKind !== 'trail_bg') return { ok: false, error: 'Invalid trail block' };
    const ids = item.rgbNodeIds || [];
    if (ids.length === 3) {
      const nodesById = new Map((projection.nodes || []).map(n => [n.id, n]));
      const rgbNodes = ids.map(id => unwrapParenNode(nodesById, nodesById.get(id)));
      if (rgbNodes.every(n => n && n.kind === 'literal' && n.valueType === 'number')) {
        return core.proposePatch(projection, [
          { type: 'setField', id: rgbNodes[0].id, field: 'value', value: String(rgb.r) },
          { type: 'setField', id: rgbNodes[1].id, field: 'value', value: String(rgb.g) },
          { type: 'setField', id: rgbNodes[2].id, field: 'value', value: String(rgb.b) }
        ]);
      }
      const alphaCap = item.capsules?.[0];
      return core.proposePatch(projection, {
        type: 'setInput',
        id: item.callNodeId,
        input: 'args',
        source: [String(rgb.r), String(rgb.g), String(rgb.b), alphaCap ? alphaCap.raw : '32']
      });
    }
    if (ids.length === 1) {
      const alphaCap = item.capsules?.[0];
      return core.proposePatch(projection, {
        type: 'setInput',
        id: item.callNodeId,
        input: 'args',
        source: [String(rgb.r), String(rgb.g), String(rgb.b), alphaCap ? alphaCap.raw : '32']
      });
    }
    return { ok: false, error: 'Unsupported trail arguments' };
  }

  // Convert visual insertion index inside an Easy container body into exact core.proposePatch destination
  function resolveBodyInsertion(projection, bodyDescriptor, visualIndex) {
    const listIds = bodyDescriptor.parentId == null
      ? projection.rootIds
      : (projection.nodes.find(n => n.id === bodyDescriptor.parentId)?.inputs?.[bodyDescriptor.input] || []);
    const children = bodyDescriptor.children || [];
    const clamped = Math.max(0, Math.min(visualIndex, children.length));

    if (clamped < children.length) {
      const targetChild = children[clamped];
      const firstId = targetChild.statementNodeIds[0];
      const idx = listIds.indexOf(firstId);
      if (idx >= 0) return { parentId: bodyDescriptor.parentId, input: bodyDescriptor.input, index: idx };
    }
    if (children.length > 0) {
      const lastChild = children[children.length - 1];
      const lastId = lastChild.statementNodeIds[lastChild.statementNodeIds.length - 1];
      const idx = listIds.indexOf(lastId);
      if (idx >= 0) return { parentId: bodyDescriptor.parentId, input: bodyDescriptor.input, index: idx + 1 };
    }
    if (bodyDescriptor.beforeNodeId) {
      const beforeIdx = listIds.indexOf(bodyDescriptor.beforeNodeId);
      if (beforeIdx >= 0) return { parentId: bodyDescriptor.parentId, input: bodyDescriptor.input, index: beforeIdx };
    }
    if (bodyDescriptor.afterNodeId) {
      const afterIdx = listIds.indexOf(bodyDescriptor.afterNodeId);
      if (afterIdx >= 0) return { parentId: bodyDescriptor.parentId, input: bodyDescriptor.input, index: afterIdx + 1 };
    }
    const base = bodyDescriptor.headSkip || 0;
    const maxIdx = Math.max(base, listIds.length - (bodyDescriptor.tailSkip || 0));
    return { parentId: bodyDescriptor.parentId, input: bodyDescriptor.input, index: Math.min(base, maxIdx) };
  }

  return Object.freeze({
    BLEND_OPTIONS,
    validateExpression,
    formatCapsuleDisplay,
    presetsForRole,
    sliderConfigForRole,
    buildEasyGraph,
    proposeCapsuleEdit,
    proposeTrailColorEdit,
    resolveBodyInsertion,
    hexToRgb,
    rgbToHex
  });
}));
