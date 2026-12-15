/* Edit:RiN Block Editor pure UI dictionaries, theme maps, color helpers, and block label formatters. */
(function (root, factory) {
  'use strict';
  root.EditRinEditorHelpers = factory();
}(typeof self !== 'undefined' ? self : globalThis, function () {
  'use strict';

  const TEXT = {
    connecting:['接続しています…','Connecting…','正在连接…'], ready:['ブロックを組み立てて、同じ作品のコードを編集できます。','Build blocks to edit this work’s JavaScript.','组装积木来编辑同一作品的 JavaScript。'],
    program:['作品の処理','Program','程序'], orphan:['外したブロックは実行されません。','Detached blocks do not run.','未连接的积木不会执行。'],
    search:['ブロックを検索','Search blocks','搜索积木'], all:['すべて','All','全部'], examples:['完成例','Examples','示例'], undo:['元に戻す','Undo','撤销'], redo:['やり直す','Redo','重做'], fit:['全体を表示','Fit blocks','适合屏幕'], runtime:['実行環境','Runtime settings','运行环境'], help:['操作の説明','Block editor help','积木编辑帮助'], cancel:['キャンセル','Cancel','取消'],
    fullscreen:['全画面','Full screen','全屏'], exitFullscreen:['分割表示','Split view','分屏'],
    readOnly:['この作品は閲覧専用です。','This work is read only.','此作品为只读。'], syntax:['コードに構文エラーがあります。表示中のブロックは編集できません。ドキュメントバーの「コード」で修正すると再開できます。','The code has a syntax error. The displayed blocks cannot be edited. Switch to Code in the document bar to fix it.','代码有语法错误，当前显示的积木无法编辑。请在文档栏切换到代码并修复。'],
    busy:['変更を反映しています…','Applying change…','正在应用更改…'], rejected:['変更を適用できませんでした。最新のコードから表示を戻しました。','The change could not be applied. Restored blocks from the current code.','无法应用更改。已从当前代码恢复积木。'],
    unsupported:['この接続の変更は安全にコードへ反映できません。コードで編集してください。','This connection cannot be changed safely here. Edit it in code.','无法安全地更改此连接。请在代码中编辑。'],
    code:['コードで編集','Edit in code','在代码中编辑'], insert:['追加する場所','Where to insert','插入位置'], before:['選択した処理の前','Before selected statement','所选语句之前'], after:['選択した処理の後','After selected statement','所选语句之后'], inside:['選択した処理の中','Inside selected statement','所选语句内部'], append:['作品の最後','End of program','程序末尾'], tray:['未接続の部品として置く','Keep as detached block','保留为未连接的积木'], replace:['選択した値を置き換える','Replace selected value','替换所选值'],
    replaceTitle:['完成例で作品を置き換える','Replace work with example','用示例替换作品'], replaceDescription:['現在のコードを完成例に置き換えます。元に戻す操作で復元できます。','This replaces the current code. Undo restores your previous work.','这将替换当前代码。撤销可恢复原作品。'], confirm:['置き換える','Replace','替换'],
    sound:['このブロックには p5.sound が必要です。実行環境から有効にしてください。','This block requires p5.sound. Enable it in Runtime settings.','此积木需要 p5.sound。请在运行环境中启用。'],
    custom:['複雑なコードはそのまま保持しています。タップしてコードで編集できます。','Custom code is preserved. Open it in the code editor to change it.','已保留自定义代码。请打开代码编辑器进行修改。'],
    empty:['検索に一致するブロックがありません。','No matching blocks.','没有匹配的积木。'],
    helpBody:['画面下の「＋ ブロックを追加」からハーフシートを開き、ブロックをタップして追加します。シート上部の「追加する場所」で挿入先（選択した処理の後・中・作品の最後など）を切り替えられます。\nブロック上の色スウォッチや数値カプセルをタップすると、その場で直接変更できます。ブロック本体をタップすると、操作バー（複製・削除・コード表示など）が開きます。\nブロックを移動するときは少し長押ししてからドラッグします。2本指のピンチ操作で拡大・縮小できます。\n上部バーやPiP小窓の全画面ボタンから、作品を大きくプレビューできます。右下のメニューからは分割表示への切り替えも行えます。\n外したブロックは保存されますが実行されません。変更は構文を検証してからコードへ反映され、元のコードは安全に保たれます。','Open the half-sheet from "+ Add block" at the bottom and tap a block to insert it. Use the "Where to insert" bar at the top of the sheet to switch the target (after/inside selected statement, end of program, etc.).\nTap a color swatch or value capsule on a block to edit it directly in place. Tap a block body to show its action bar (duplicate, delete, code preview, etc.).\nTo move a block, press and hold it briefly, then drag. Pinch with two fingers to zoom.\nUse the full-screen preview button in the top bar or floating PiP header to inspect your artwork at full size, or switch to split view from the More actions menu.\nDetached blocks are saved but do not run. Changes are syntax-checked before updating your source code.','点击底部的“＋ 添加积木”打开半屏面板，点击积木即可插入。可通过面板顶部的“插入位置”栏切换目标位置（所选语句之后、内部、程序末尾等）。\n点击积木上的颜色色块或数值胶囊可直接就地修改。点击积木本体会显示操作栏（复制、删除、代码预览等）。\n移动积木时，先按住片刻再拖动。双指捏合可缩放画布。\n点击顶部栏或悬浮小窗标题栏的全屏按钮可全屏预览作品，也可在右下角菜单中切换分屏视图。\n未连接的积木会保存但不会执行。所有更改都会先进行语法检查，确保原始代码安全。'],
    add:['追加','Add','添加'], more:['その他の操作','More options','更多操作'], zoomReset:['拡大率を100%に戻す','Reset zoom to 100%','缩放重置为 100%'], close:['閉じる','Close','关闭'],
    actItems:['項目を編集','Edit items','编辑项目'], actCode:['コード','Code','代码'], actDuplicate:['複製','Duplicate','复制'], actDelete:['削除','Delete','删除'], actColor:['色','Color','颜色'], actNumber:['数値','Number','数值'], actName:['名前','Name','名称'], actCollapse:['折りたたむ','Collapse','折叠'], actExpand:['展開','Expand','展开'], actError:['エラー','Error','错误'], actMore:['その他','More','更多'],
    easyMode:['かんたん','Easy','简易'], detailedMode:['詳細','Detailed','详细'], switchToEasy:['かんたんブロックに切り替え','Switch to Easy blocks','切换到简易积木'], switchToDetailed:['詳細ブロックに切り替え','Switch to Detailed blocks','切换到详细积木'],
    codePreview:['コードプレビュー','Code preview','代码预览'], openInEditor:['テキストエディタで開く','Open in editor','在代码编辑器中打开'], copied:['コピーしました','Copied','已复制'], copy:['コピー','Copy','复制'], selectedBlock:['選択ブロック','Selected block','已选积木'], entireProgram:['作品全体のコード','Entire program code','全部作品代码'], copyFailed:['コピーできませんでした','Failed to copy','复制失败'], jumpToCode:['コードで位置を確認','Jump to code','在代码中查看'],
    waiting:['ブロックエディターの応答がありません。コードは保持されています。モードを切り替えて再度開いてください。','The block editor is not responding. Your code is preserved. Switch modes and open it again.','积木编辑器无响应。代码已保留。请切换模式后重新打开。'],
  };

  const THEME_VARS = {
    background:'--bg', surface:'--surface', surfaceContainerLow:'--surface-low',
    surfaceContainer:'--surface-container', surfaceContainerHigh:'--surface-high',
    surfaceContainerHighest:'--surface-highest', surfaceContainerLowest:'--surface-lowest',
    onSurface:'--text', onSurfaceVariant:'--muted', outline:'--outline',
    outlineVariant:'--outline-variant', primary:'--primary', onPrimary:'--on-primary',
    primaryContainer:'--primary-container', onPrimaryContainer:'--on-primary-container',
    secondaryContainer:'--secondary-container', onSecondaryContainer:'--on-secondary-container',
    error:'--error', errorContainer:'--error-container', onErrorContainer:'--on-error-container'
  };

  const COLOR_CALLS = ['fill','stroke','background','color','ambientMaterial','specularMaterial'];

  const hash = text => {
    let n = 2166136261;
    for (let i = 0; i < text.length; i++) {
      n ^= text.charCodeAt(i);
      n = Math.imul(n, 16777619);
    }
    return (n >>> 0).toString(36);
  };

  function displayPreferences(value) {
    return {
      fontSize: Number.isFinite(Number(value?.fontSize)) ? Math.max(12, Math.min(22, Number(value.fontSize))) : 12.5,
      density: value?.density === 'comfortable' ? 'comfortable' : 'standard'
    };
  }

  function normalizeHex(hex) {
    let h = String(hex || '').trim();
    if (!h.startsWith('#')) h = '#' + h;
    if (/^#[0-9a-f]{3}$/i.test(h)) h = '#' + h.slice(1).split('').map(c => c + c).join('');
    return /^#[0-9a-f]{6}$/i.test(h) ? h.toLowerCase() : '#6c5ce7';
  }

  function hexToRgb(hex) {
    const h = normalizeHex(hex);
    const m = /^#([a-f\d]{2})([a-f\d]{2})([a-f\d]{2})$/i.exec(h);
    return m ? { r: parseInt(m[1], 16), g: parseInt(m[2], 16), b: parseInt(m[3], 16) } : { r: 108, g: 92, b: 231 };
  }

  function rgbToHex(r, g, b) {
    const clamp = v => Math.max(0, Math.min(255, Math.round(v)));
    return '#' + [clamp(r), clamp(g), clamp(b)].map(x => x.toString(16).padStart(2, '0')).join('');
  }

  const FIELD_LABELS = {
    name:['名前','name','名称'], params:['引数','parameters','参数'], value:['値','value','值'],
    operator:['演算','operator','运算'], kind:['宣言','declaration','声明'], async:['非同期','async','异步'],
    text:['内容','text','内容'], code:['コード','code','代码']
  };
  const INPUT_LABELS = {
    body:['処理','body','语句'], test:['条件','condition','条件'], consequent:['条件成立','then','成立时'],
    alternate:['それ以外','else','否则'], expression:['実行','expression','表达式'], callee:['関数','function','函数'],
    args:['引数','arguments','参数'], left:['左','left','左'], right:['右','right','右'],
    argument:['値','value','值'], init:['初期値','initial','初始值'], update:['更新','update','更新'],
    declarations:['変数','variables','变量'], elements:['要素','items','元素'], object:['対象','object','对象'],
    property:['項目','property','属性'], name:['名前','name','名称']
  };
  const ARG_LABELS = {
    width:['幅','width','宽'], height:['高さ','height','高'], diameter:['直径','diameter','直径'],
    radius:['半径','radius','半径'], color:['色','color','颜色'], text:['文字','text','文本'],
    angle:['角度','angle','角度'], size:['大きさ','size','大小'], weight:['太さ','weight','宽度'],
    factor:['倍率','factor','倍数'], minimum:['最小','min','最小'], maximum:['最大','max','最大'],
    file:['ファイル','file','文件'],
    x1:['x1','x1','x1'], y1:['y1','y1','y1'], x2:['x2','x2','x2'], y2:['y2','y2','y2'],
    start:['始点','start','起点'], stop:['終点','stop','终点'], amount:['割合','amount','比例'],
    value:['値','value','值'], a:['値A','a','值A'], b:['値B','b','值B']
  };

  const langIdx = language => (language === 'en' ? 1 : language === 'zh' ? 2 : 0);
  const fieldLabelFor = (key, language) => (FIELD_LABELS[key] || [key, key, key])[langIdx(language)];
  const inputLabelFor = (key, language) => (INPUT_LABELS[key] || [key, key, key])[langIdx(language)];

  function cleanDisplayTitle(raw, language) {
    let text = String(raw || '').trim();
    text = text.replace(/\s+·\s*[A-Za-z0-9_$@.]+$/, '');
    if (language !== 'en') {
      text = text.replace(/\s+(?:@[A-Za-z]+|[A-Za-z_$][A-Za-z0-9_$.]*)$/, '');
      text = text.replace(/（0から数える）$/, '').replace(/ · 索引从 0 开始$/, '');
    }
    return text.trim() || String(raw || '');
  }

  function simpleCallee(node) {
    return typeof node.calleeName === 'string' && /^[\w$]+(?:\.[\w$]+)*$/.test(node.calleeName);
  }

  function captionFor(node, language, labelFn, C) {
    const words = (ja, en, zh) => (language === 'en' ? en : language === 'zh' ? zh : ja);
    const fieldsOf = n => n.fields || {};
    if (node.kind === 'p5_call') {
      const entry = C.P5_CALLS[node.calleeName];
      return entry ? cleanDisplayTitle(labelFn(entry.label), language) : node.calleeName;
    }
    if (['call', 'new'].includes(node.kind) && simpleCallee(node)) {
      if (node.calleeName?.endsWith('.push')) return words('配列に追加', 'Append', '追加到数组');
      if (node.calleeName?.endsWith('.pop')) return words('末尾を取り出す', 'Remove last', '取出末尾');
      return node.kind === 'new' ? (labelFn(C.NODE_LABELS.new) + ' ' + node.calleeName) : node.calleeName;
    }
    if (node.kind === 'function' && node.event) {
      const fnName = fieldsOf(node).name?.value;
      const ev = C.EVENTS.find(e => e.name === fnName);
      return cleanDisplayTitle(
        ev ? labelFn(ev.label) : ({
          setup: language === 'en' ? 'Once at start' : language === 'zh' ? '启动时' : '最初に一度',
          draw: language === 'en' ? 'Every frame' : language === 'zh' ? '每一帧' : '毎フレーム'
        }[fnName] || labelFn(C.NODE_LABELS.function)),
        language
      );
    }
    if (node.kind === 'member') {
      if (node.computed) return words('配列の要素 [ ]', 'Array item [ ]', '数组元素 [ ]');
      if (node.raw?.endsWith('.length')) return words('要素数', 'Length', '长度');
      return labelFn(C.NODE_LABELS.member) || node.kind;
    }
    return labelFn(C.NODE_LABELS[node.kind]) || node.kind;
  }

  function argumentLabelFor(node, index, language, C) {
    const key = C.P5_CALLS[node.calleeName]?.args?.[index] || String(index);
    return (ARG_LABELS[key] || [key, key, key])[langIdx(language)];
  }

  return {
    TEXT,
    THEME_VARS,
    COLOR_CALLS,
    hash,
    displayPreferences,
    normalizeHex,
    hexToRgb,
    rgbToHex,
    fieldLabelFor,
    inputLabelFor,
    cleanDisplayTitle,
    simpleCallee,
    captionFor,
    argumentLabelFor
  };
}));
