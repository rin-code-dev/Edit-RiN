package com.hikariatelier.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.os.ConfigurationCompat
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

internal data class ReleaseFeature(
    val iconRes: Int,
    val titleEn: String,
    val titleJa: String,
    val descEn: String,
    val descJa: String
)

internal data class ReleaseNote(
    val versionName: String,
    val versionCode: Int,
    val titleEn: String,
    val titleJa: String,
    val features: List<ReleaseFeature>
)

internal val APP_RELEASE_NOTES = listOf(
    ReleaseNote(
        versionName = "4.4.0",
        versionCode = 44,
        titleEn = "What's New in v4.4.0",
        titleJa = "v4.4.0 の更新内容",
        features = listOf(
            ReleaseFeature(
                iconRes = R.drawable.ic_tune,
                titleEn = "Aurora & Kinari Themes and Crisp Light",
                titleJa = "Aurora・生成り・新ライトテーマと並び順整理",
                descEn = "Added the Aurora theme, separated Kinari as its own warm paper theme, refreshed Light, and reordered theme swatches in Settings.",
                descJa = "新テーマ「Aurora」と独立した「生成り kinari」、白基調の「ライト」を揃え、設定画面のテーマ並び順を整理しました。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_fullscreen,
                titleEn = "Smooth Progressive Top Blur",
                titleJa = "上部オーバーレイの滑らかなプログレッシブブラー",
                descEn = "Added Haze 2.2 progressive blur behind top toolbars in the Gallery and Settings screens with a feathered bottom dissolve.",
                descJa = "作品ギャラリーと設定画面の上部バー背後に、境目が自然に溶け消えるプログレッシブブラーを導入しました。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_code,
                titleEn = "WebView, Update & Storage Hardening",
                titleJa = "WebView・更新・保存の安全性と内部構造の強化",
                descEn = "Hardened WebView subframe navigation and update URL checks, improved standalone HTML export and DB sync, and refined block-editor helpers.",
                descJa = "WebViewやアプリ更新URLの検証強化、HTML出力とDB同期の堅牢化、ブロックエディタ補助の整理とテスト拡充を行いました。"
            )
        )
    ),
    ReleaseNote(
        versionName = "4.3.0",
        versionCode = 43,
        titleEn = "What's New in v4.3.0",
        titleJa = "v4.3.0 の更新内容",
        features = listOf(
            ReleaseFeature(
                iconRes = R.drawable.ic_tune,
                titleEn = "Streamlined Block Mode & 3-Icon Pill",
                titleJa = "ブロックモードのUI整理・スリム化",
                descEn = "Compacted the bottom dock, consolidated overflow actions to 6 items, unified work search tabs, simplified palette categories to 6 groups, and shrank block actions to a 3-icon pill.",
                descJa = "下部ドックや6項目メニュー・タブ統合検索・6カテゴリーの1行パレット・アイコン3つの操作ピルへ整理し、キャンバスを広く使えるようにしました。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_auto_run,
                titleEn = "Detailed Default & Easy-Mode Hint",
                titleJa = "詳細デフォルト化とかんたん切替案内",
                descEn = "Detailed blocks are now the default projection, with a dismissible one-tap hint banner in Detailed mode so newcomers can easily discover and switch to Easy blocks.",
                descJa = "詳細ブロックをデフォルト表示としつつ、初見の方でも1タップでかんたんブロックを試せる案内バナーを追加しました。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_fullscreen,
                titleEn = "Cleaner Canvas, PiP & Theme Polish",
                titleJa = "キャンバス・PiP重なり解消とテーマ洗練",
                descEn = "Simplified detached-part visuals and labels, removed duplicate top-bar/PiP/error chrome in block mode, and refined theme colors, gallery cards, and new-work creation.",
                descJa = "未接続部品や表記の簡潔化、全画面PiPと上部バー・エラー表示の重複解消に加え、テーマ配色やギャラリー・新規作成画面を洗練しました。"
            )
        )
    ),
    ReleaseNote(
        versionName = "4.2.0",
        versionCode = 42,
        titleEn = "What's New in v4.2.0",
        titleJa = "v4.2.0 の更新内容",
        features = listOf(
            ReleaseFeature(
                iconRes = R.drawable.ic_tune,
                titleEn = "Parameter Presets, Morphing & 2D XY Pad",
                titleJa = "パラメータのプリセット・補間・2D XYパッド",
                descEn = "Save and switch parameter presets with 650 ms morphing or an A↔B blend slider, use @rin xy 2D pads, and adjust fullscreen parameters alongside a PiP preview in portrait.",
                descJa = "パラメータ値の保存・切替・650ms補間・A↔Bブレンドに対応し、@rin xy の2Dパッドと縦画面全画面パラメータ時のPiPプレビューを追加しました。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_search,
                titleEn = "Cross-Work Code Search & Custom Covers",
                titleJa = "作品横断のコード検索と手動サムネイル",
                descEn = "Search code across folders in the gallery with file:line snippets and direct jumps, and lock or reset custom cover thumbnails from any preview frame.",
                descJa = "ギャラリーからフォルダーを横断してfile:line付きでコード検索・直接ジャンプでき、任意フレームを保護付きサムネイルとして保存・リセットできます。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_camera,
                titleEn = "1-Frame Step, FPS HUD, REPL & Frame-Sync GIF",
                titleJa = "1コマ送り・FPS HUD・REPL・フレーム同期録画",
                descEn = "Added live FPS/frame/size HUD, +1 frame stepping while paused, a console JS REPL with history, timed loop presets, and 30 fps frame-synced GIF recording.",
                descJa = "リアルタイムFPS/フレーム/解像度HUD、一時停止中の+1コマ送り、履歴付きコンソールREPL、30fpsフレーム同期GIF録画を追加しました。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_outline,
                titleEn = "Shaders, Code Outline & Block Mode Expansion",
                titleJa = "GLSL強調・アウトライン・ブロック拡張",
                descEn = "Added GLSL syntax highlighting, expanded p5/brush/Matter/GLSL completions, an Outline jump dialog, and new block templates with whole-code preview scrolling.",
                descJa = "GLSLシンタックス強調、補完拡充、コードアウトライン一覧ジャンプ、ブロック用パラメータ/brush/Matterテンプレートと全体コード強調を追加しました。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_code,
                titleEn = "Performance Overhaul & Overlay Fixes",
                titleJa = "アプリ全体の高速化再設計とUI修正",
                descEn = "Moved gallery metadata I/O off the main thread, eliminated animation recompositions and hot-path SubcomposeLayouts, kept the editor mounted under Settings, and refined preview action trays and popups.",
                descJa = "ギャラリーI/Oの非同期キャッシュ化や再構成・サブコンポジション削減により全体動作を高速化し、カメラトレイ残留や全画面パネル溢れを修正しました。"
            )
        )
    ),
    ReleaseNote(
        versionName = "4.1.0",
        versionCode = 41,
        titleEn = "What's New in v4.1.0",
        titleJa = "v4.1.0 の更新内容",
        features = listOf(
            ReleaseFeature(
                iconRes = R.drawable.ic_rotate,
                titleEn = "Redesigned Landscape Workspace & Gallery",
                titleJa = "横画面UIの全面刷新",
                descEn = "Added an evenly spaced vertical tool rail, balanced 50/50 editor and 1:1 preview layout, and a minimal sidebar + square-thumbnail gallery with full-text sample cards.",
                descJa = "均等間隔の縦ツールレール、1:1作品に最適化した左右バランス、サイドバーと1:1正方形サムネイルのモダンな作品選択画面（サンプル解説カード対応）へ刷新しました。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_folder_code,
                titleEn = "Floating Unit Modals & Unified Controls",
                titleJa = "浮遊ユニットUIと操作パーツの統一",
                descEn = "Menus, inspectors, and dialogs now appear as bordered floating Units across both orientations, with unified button shapes, crisp light-mode colors, and consistent touch highlights.",
                descJa = "作品メニューや設定シートを縦横共通の枠付きユニットへ刷新し、ライトモードの配色・ボタン形状・タッチ時の選択背景を統一しました。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_code,
                titleEn = "Compact Portrait Editor Overlay",
                titleJa = "縦画面エディターの省スペース化",
                descEn = "Replaced the portrait top file bar with a floating mode/file capsule that hides redundant sketch.js labels on single-file works and auto-hides while typing.",
                descJa = "縦画面のコード編集時に単一ファイルではファイル名を省略し、入力中は自動で隠れるフロートカプセルへ変更してコード表示領域を広げました。"
            )
        )
    ),
    ReleaseNote(
        versionName = "4.0.1",
        versionCode = 40,
        titleEn = "What's New in v4.0.1",
        titleJa = "v4.0.1 の更新内容",
        features = listOf(
            ReleaseFeature(
                iconRes = R.drawable.ic_export_js,
                titleEn = "Safe Standalone HTML Export",
                titleJa = "HTML書き出しの安全性向上",
                descEn = "Resolves only actual tag references to preserve external CDN URLs, embedded scripts, and comments without corruption.",
                descJa = "実際のタグ参照先のみを解析・処理し、外部CDNのURLやインラインコード、コメントの破損を防止します。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_import_js,
                titleEn = "Safe JS Import with Size Guard",
                titleJa = "JS取り込みの安全性向上",
                descEn = "Enforces a 16 MiB limit during stream reading, shows localized error reasons, and preserves active editor code on failure.",
                descJa = "ストリーム読み込み中に16 MiB制限を適用し、上限超過の理由を多言語で表示して現在の編集内容を保護します。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_assets,
                titleEn = "Audio Asset Lifecycle Management",
                titleJa = "音声素材のライフサイクル管理",
                descEn = "Pauses audio playback upon backgrounding without auto-resuming on return, and cleanly detaches media listeners on disposal.",
                descJa = "アプリの背景移行時に音声を一時停止して復帰時の自動再生を防止し、ダイアログ終了時のリスナー解放とリソース管理を強化しました。"
            )
        )
    ),
    ReleaseNote(
        versionName = "4.0.0",
        versionCode = 39,
        titleEn = "What's New in v4.0.0",
        titleJa = "v4.0.0 の更新内容",
        features = listOf(
            ReleaseFeature(
                iconRes = R.drawable.ic_folder_code,
                titleEn = "JavaScript Block Mode",
                titleJa = "ブロックによるJavaScript編集（ブロックモード）",
                descEn = "Build and edit p5.js sketches visually with blocks while keeping sketch.js as the single source of truth. Includes direct color/number capsule editing, a bottom block dock, function navigation, and floating PiP preview.",
                descJa = "sketch.jsを唯一の正本として保ったまま、ブロックで視覚的にコードを組み立て・編集できます。色スウォッチや数値カプセルの直接操作、下部ブロックドック、関数一覧・検索、PiP小窓プレビューに対応しました。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_history,
                titleEn = "Unified History & Snapshots",
                titleJa = "保存履歴とスナップショットの統合",
                descEn = "Browse auto-save history and named snapshots in a single sheet with category filters, clear restoration scope badges (code, extra files, parameters, block layout), and a preview of the code to restore with an indication of whether it matches the current code.",
                descJa = "自動保存履歴と名前付きスナップショットを1つのシートに統合しました。種別フィルターや復元対象範囲（コード・追加ファイル・パラメータ・ブロック配置）の明示、復元するコードの表示と、現在のコードとの一致確認を行えます。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_tune,
                titleEn = "Unified Inspector & Safe Action Guards",
                titleJa = "作品設定の統合と保存・実行時の保護",
                descEn = "Select all 6 preview aspect ratios directly in the project inspector, return smoothly from sub-dialogs, and automatically flush active block edits before saving, running, or switching files.",
                descJa = "作品設定シートで全6種類のプレビュー比率を切り替えられるようになり、子画面から元の設定画面へ戻れるようにしました。保存・実行・ファイル切替時のブロック編集確定と安全性チェックも共通化しています。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_help,
                titleEn = "Expanded Onboarding & User Guide",
                titleJa = "初回ツアーと使い方ガイドの更新",
                descEn = "Added an interactive Block Mode step to the onboarding tour and updated the built-in user guide to cover block editing and the unified history workflow.",
                descJa = "初回ツアーとアプリ内の使い方ガイドに、ブロックモードの模擬操作と統合履歴シートの解説を追加しました。"
            )
        )
    ),
    ReleaseNote(
        versionName = "3.2.1",
        versionCode = 38,
        titleEn = "What's New in v3.2.1",
        titleJa = "v3.2.1 の更新内容",
        features = listOf(
            ReleaseFeature(R.drawable.ic_share_card, "Tweet code golf", "つぶやきProcessing用のコード圧縮",
                "Shorten recursive helpers and repeated p5 calls while preserving literal text. Try the result before applying it.",
                "再帰関数や繰り返すp5関数を短くし、文字列などの内容は保持します。反映前に結果を試してください。"),
            ReleaseFeature(R.drawable.ic_tune, "Live editing fixes", "ライブ編集の修正",
                "Keep variable-watch declaration scopes and update annotated constants in classic scripts and modules.",
                "変数ウォッチの有効範囲を保持し、注釈付きconst変数への操作を通常JSとモジュールに反映します。"),
            ReleaseFeature(R.drawable.ic_code, "HTML export fixes", "HTML書き出しの修正",
                "Export parameter values, the selected module entry, and relative module dependencies.",
                "パラメータ値と指定した開始モジュール、相対インポート先をHTMLへ埋め込みます。")
        )
    ),
    ReleaseNote(
        versionName = "3.2.0",
        versionCode = 37,
        titleEn = "What's New in v3.2.0",
        titleJa = "v3.2.0 の更新内容",
        features = listOf(
            ReleaseFeature(
                iconRes = R.drawable.ic_help,
                titleEn = "Interactive Editor Practice Tour",
                titleJa = "エディター実践ツアーの新設",
                descEn = "Hands-on 4-step interactive tour to try real-time watch badges, live sliders, and code compression in a safe mock sandbox with a quick sample-creation action.",
                descJa = "リアルタイム変数ウォッチやスライダー、コード圧縮を実際に体験できる全4ステップの対話型ツアーを追加。終了後は専用サンプル作品をすぐに試せます。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_system_update,
                titleEn = "Improved In-App Update Dialog",
                titleJa = "アプリ内更新画面の改善",
                descEn = "Shows download progress and loads release highlights from GitHub Releases.",
                descJa = "ダウンロード進捗の表示と、GitHub Releasesからの更新内容の読み込みに対応しました。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_tune,
                titleEn = "Startup Tour Dispatch & Watch Fade",
                titleJa = "起動時のツアー案内と変数ウォッチの透過表示",
                descEn = "New installs launch Onboarding; updates launch the Practice Tour when updated. Cursor lines over inline watches automatically fade and pass touches through.",
                descJa = "新規インストール時は初回ツアー、更新時は新しいツアーがある場合に案内を表示します。カーソル行と重なる変数ウォッチは自動で半透明になります。"
            )
        )
    ),
    ReleaseNote(
        versionName = "3.1.0",
        versionCode = 36,
        titleEn = "What's New in v3.1.0",
        titleJa = "v3.1.0 の更新内容",
        features = listOf(
            ReleaseFeature(
                iconRes = R.drawable.ic_tune,
                titleEn = "Comment-Driven Live Parameters",
                titleJa = "コメント記法によるパラメータ操作",
                descEn = "Declare parameters using inline comments like // @slider and // @color. Adjusting the UI instantly updates both running preview and code literals with grouped undo.",
                descJa = "// @slider や // @color などのコメントを書くだけで操作スライダーが表示され、ドラッグ操作がプレビューとコードの数値に反映されます（Undo集約対応）。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_share_card,
                titleEn = "#つぶやきProcessing & Code Minify",
                titleJa = "#つぶやきProcessing 向けの文字数表示とコード短縮",
                descEn = "Includes a 140/280 char HUD gauge, compact share sheet, and code compression to fit sketches into a single post.",
                descJa = "140/280字の文字数表示と専用シェアシートを搭載しました。余分な記述を削るコード短縮でSNS投稿用に整えられます。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_pip_opacity,
                titleEn = "PiP Auto-Fade and Tap-Through Editing",
                titleJa = "PiP小窓の自動透過と背面コードのタップ編集",
                descEn = "Floating preview lowers opacity to 25% when hovering over cursor lines. Tap directly on the preview to focus the editor and edit the code underneath.",
                descJa = "編集中のカーソル行と小窓が重なると自動で半透明になります。小窓の上から背後のコードを直接タップしてそのまま編集を続けられます。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_assets,
                titleEn = "Asset Streaming & Reduced Memory Usage",
                titleJa = "素材の読み込み改善とメモリ使用量の削減",
                descEn = "Updates images, audio, and JSON files via streamed URL references, paired with lazy-loaded reference catalogs to reduce startup memory.",
                descJa = "大容量の画像・音声・フォント・JSONをストリーム参照で読み込み、リファレンス等の遅延読み込みによって起動時のメモリ使用量を抑えました。"
            )
        )
    ),
    ReleaseNote(
        versionName = "3.0.0",
        versionCode = 35,
        titleEn = "What's New in v3.0.0",
        titleJa = "v3.0.0 の更新内容",
        features = listOf(
            ReleaseFeature(
                iconRes = R.drawable.ic_play,
                titleEn = "Live Preview Updates Without Reloading",
                titleJa = "リロードなしのプレビュー更新",
                descEn = "Applies code changes to the running canvas without white-screen flashes or audio stutter.",
                descJa = "画面の白フラッシュや音切れを抑え、実行中のキャンバスへコード変更を反映します。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_fullscreen,
                titleEn = "Floating PiP Preview & State Persistence",
                titleJa = "PiP小窓プレビューと位置・サイズの保持",
                descEn = "Floating thumbnail preview docks to corners during typing in portrait mode with S/M/L presets. Corner snaps, transparency, and sizes persist seamlessly across your session.",
                descJa = "縦画面の文字入力時、作品が四隅にスナップする小窓（PiP）として浮遊表示。サイズ・四隅位置・透過・最小化の状態はセッション内で安全に記憶されます。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_scrub,
                titleEn = "2-Axis Scrub, Color Palette & Quick Symbols",
                titleJa = "2軸スクラブ、インラインカラー & 記号入力バー",
                descEn = "Drag horizontally to scrub numbers, vertically to change scale. Tap color literals to pick from an inline palette, and quickly insert coding symbols from the accessory bar.",
                descJa = "左右ドラッグで数値増減、上下ドラッグで桁倍率変更。カラーコードをタップするとインラインパレットが開き、記号入力バーから素早くシンボルを入力できます。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_code,
                titleEn = "Piece Table Buffer & Virtualized Editor",
                titleJa = "高速テキストバッファ & 仮想化エディター",
                descEn = "Fluid 120fps editing backed by a Piece Table text buffer and viewport virtualization, keeping large sketches responsive with instant syntax highlighting.",
                descJa = "Piece Tableバッファと可視行のみを描画する仮想化レンダラーにより、数千行の大規模コードでも120fpsの滑らかな操作感を維持します。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_help,
                titleEn = "Expanded 8-Step Tour & Streamlined Setup",
                titleJa = "入門ツアーの拡張（全8ステップ）& 初回案内の整理",
                descEn = "Interactive onboarding now covers editor tools and PiP preview. Fresh setups follow a clean, sequential flow from tour, to release highlights, to folder selection.",
                descJa = "対話型の入門ツアーにエディター便利機能とPiP小窓プレビューを追加（全8ステップ）。新規起動時の案内も「ツアー → 更新内容 → フォルダー選択」の順に整えました。"
            )
        )
    ),
    ReleaseNote(
        versionName = "2.5.0",
        versionCode = 34,
        titleEn = "What's New in v2.5.0",
        titleJa = "v2.5.0 の更新内容",
        features = listOf(
            ReleaseFeature(
                iconRes = R.drawable.ic_tune,
                titleEn = "Adaptive Parameter Controls",
                titleJa = "向きに合わせたパラメータ操作",
                descEn = "In landscape mode, parameters now dock beside the preview for live tweaking. Portrait mode retains the convenient bottom sheet.",
                descJa = "横画面ではプレビュー横にパラメータパネルが常駐して操作しやすくなりました。縦画面では使い慣れたボトムシートで調整できます。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_code,
                titleEn = "Expanded Editor Layout",
                titleJa = "エディター表示とレイアウトの改善",
                descEn = "Fixed editor overflow when inspecting sample sketches. Expanding the editor extends upward while keeping comfortable bottom margins.",
                descJa = "サンプル作品のコードを開いた際の下部見切れを解消しました。エディターを開いた際も上方向に自然に広がり、コードが読みやすくなりました。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_history,
                titleEn = "Refreshed About & Official Links",
                titleJa = "アプリ情報画面の刷新と公式リンク",
                descEn = "Redesigned About section into 3 organized cards with quick links to the official website and GitHub repository.",
                descJa = "アプリ情報画面を3つのカードに整理し、公式サイトやGitHubリポジトリへの直接リンクを追加しました。アプリアイコン表示も安定化しています。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_play,
                titleEn = "Weave Sample & Onboarding Tour",
                titleJa = "新サンプル「Weave」とガイドツアー",
                descEn = "Explore the new Weave generative art sample, try out the beginner onboarding tour, and export standalone HTML sketches.",
                descJa = "波形生成サンプル「Weave」を追加しました。基本操作を学べるオンボーディングツアーや、単体HTMLファイルの書き出しにも対応しています。"
            )
        )
    ),
    ReleaseNote(
        versionName = "2.4.0",
        versionCode = 33,
        titleEn = "What's New in v2.4.0",
        titleJa = "v2.4.0 の更新内容",
        features = listOf(
            ReleaseFeature(
                iconRes = R.drawable.ic_play,
                titleEn = "Interactive User Guide",
                titleJa = "対話型ユーザーガイドと練習画面",
                descEn = "The user guide now features hands-on practice directly inside the app. Try out sliders, parameters, pause/resume, and snapshots in an isolated canvas without affecting your works.",
                descJa = "ユーザーガイドに操作を試せる練習画面を追加しました。実際の作品に影響を与えることなく、スライダーやパラメータ調整、一時停止・再開、スナップショットなどの基本操作を体験できます。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_tune,
                titleEn = "Refined Studio Sliders",
                titleJa = "スライダーと操作パネルの刷新",
                descEn = "Adopted slim-rail studio sliders for parameter adjustments, font size settings, and color controls, matching the aesthetic of the official website.",
                descJa = "パラメータ調整やフォントサイズ設定、カスタムカラー設定のスライダーを、公式Webサイトのデザインに合わせた薄型レールとフェーダーに刷新しました。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_history,
                titleEn = "Streamlined History & Settings",
                titleJa = "履歴メニューと設定画面の整理",
                descEn = "Consolidated snapshots and restore actions into a single History dropdown menu, and updated theme selection in Settings to a smooth scrollable chip row.",
                descJa = "プレビュー操作のスナップショットと保存済み復元を1つの「履歴」ドロップダウンに統合してツールバーをすっきりさせ、設定画面のテーマ選択を横スクロールチップに変更しました。"
            )
        )
    ),
    ReleaseNote(
        versionName = "2.3.2",
        versionCode = 32,
        titleEn = "What's New in v2.3.2",
        titleJa = "v2.3.2 の更新内容",
        features = listOf(
            ReleaseFeature(
                iconRes = R.drawable.ic_history,
                titleEn = "Android 11 or Later",
                titleJa = "対応OSをAndroid 11以降に変更",
                descEn = "v2.3.2 requires Android 11 or later. Android 6–10 devices cannot install this version; the previously published v2.3.1 supports Android 6.0 or later.",
                descJa = "v2.3.2はAndroid 11以降に対応しています。Android 6〜10の端末にはインストールできません。公開済みのv2.3.1はAndroid 6.0以降に対応しています。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_camera,
                titleEn = "Thumbnail Generation Improvements",
                titleJa = "サムネイルの生成を改善",
                descEn = "Added bundled thumbnails for supported samples. Generation prioritizes visible works, pauses during scrolling, saving, and recording, and adjusts to device load and memory.",
                descJa = "一部のサンプルにサムネイル画像を同梱しました。一覧で見えている作品から優先して生成し、スクロール・保存・録画中は一時停止します。端末の負荷や空きメモリに応じて処理を調整します。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_tune,
                titleEn = "Thumbnail Cache Improvements",
                titleJa = "サムネイルの再生成を見直し",
                descEn = "Unchanged thumbnails are reused. Changes to code, assets, or parameters trigger an update, while newer images from the visible preview take priority.",
                descJa = "コード・素材・パラメータの変更を確認し、変わっていないサムネイルを再利用します。表示中のプレビューから保存した新しい画像を優先します。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_play,
                titleEn = "Gallery and Preview Transitions",
                titleJa = "作品一覧からプレビューへの切り替えを改善",
                descEn = "Revised gallery and editor animations. The selected thumbnail stays visible until the preview’s first frame is drawn.",
                descJa = "作品一覧とエディタの切り替えアニメーションを見直しました。プレビューの最初の描画が完了するまでは、選んだ作品のサムネイルを表示します。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_code,
                titleEn = "Work Switching During Saves",
                titleJa = "保存中の作品切り替えを改善",
                descEn = "Selecting another work during a save now waits for completion and opens your latest selection. If saving fails, the switch is canceled and your current edits are kept.",
                descJa = "保存中に別の作品を選ぶと、保存完了後に最後に選んだ作品へ切り替わります。保存に失敗した場合は切り替えを中止し、現在の編集内容を残します。"
            )
        )
    ),
    ReleaseNote(
        versionName = "2.3.1",
        versionCode = 31,
        titleEn = "What's New in v2.3.1",
        titleJa = "v2.3.1 の更新内容",
        features = listOf(
            ReleaseFeature(
                iconRes = R.drawable.ic_code,
                titleEn = "Code Folding Fix",
                titleJa = "コードの折りたたみを修正",
                descEn = "Fixed folding arrows that could stop responding after loading or editing code. This also applies to read-only samples.",
                descJa = "コードの読み込み後や編集中に、矢印をタップしても折りたためないことがある問題を修正しました。閲覧専用のサンプルも対象です。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_tune,
                titleEn = "Aligned Line Numbers",
                titleJa = "行番号の表示ずれを修正",
                descEn = "Fixed line numbers and folding arrows wrapping or becoming misaligned with some fonts and font sizes.",
                descJa = "フォントや文字サイズによって、行番号や折りたたみの矢印が折り返され、コードの行とずれる問題を修正しました。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_camera,
                titleEn = "Automatic Gallery Thumbnails",
                titleJa = "作品のサムネイルを自動生成",
                descEn = "After installation or an update, saved works and samples get gallery thumbnails in the background without switching your current work. No sound plays and no camera or microphone permission is requested. Some sketches may not produce a thumbnail.",
                descJa = "インストール後や更新後に、保存済みの作品とサンプルのサムネイルを生成します。開いている作品は切り替わらず、音の再生やカメラ・マイクの許可要求もありません。作品によっては生成できない場合があります。"
            )
        )
    ),
    ReleaseNote(
        versionName = "2.3.0",
        versionCode = 30,
        titleEn = "What's New in v2.3.0",
        titleJa = "v2.3.0 の更新内容",
        features = listOf(
            ReleaseFeature(
                iconRes = R.drawable.ic_history,
                titleEn = "Update Within the App",
                titleJa = "アプリ内で更新",
                descEn = "Download future release updates within the app, then install through Android’s confirmation screen. Progress and cancellation are available. Save your edits before installing.",
                descJa = "今後の正式版の更新は、アプリ内でダウンロードし、Androidの確認画面からインストールできます。進捗の確認や中止もできます。インストール前に、編集中の作品を保存してください。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_play,
                titleEn = "Explore the New Samples",
                titleJa = "新しいサンプルを試す",
                descEn = "Try Palette, Ripples, and Sensor, alongside refreshed existing samples. Explore touch, sound, camera input, and device motion, then copy a sample to edit.",
                descJa = "Palette・Ripples・Sensorを追加し、既存のサンプルも作り直しました。タッチ・音・カメラ・端末の動きを試し、コピーして編集できます。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_code,
                titleEn = "Tools for Writing Code",
                titleJa = "コードを書きやすく",
                descEn = "Search the p5.js reference, copy examples, or insert code. Formatting preserves your selection, and code folding now works in read-only samples.",
                descJa = "p5.jsリファレンスで関数を検索し、例をコピーしたり、コードを挿入したりできます。コード整形後も選択範囲を引き継ぎ、閲覧専用サンプルの折りたたみも修正しました。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_snippet,
                titleEn = "Templates and a Clearer Guide",
                titleJa = "テンプレートと案内を見直し",
                descEn = "Start with small templates and follow the revised guide from editing to export. Sample comments follow the app language, and Japanese interface text is clearer.",
                descJa = "小さなテンプレートと使い方ガイドで、編集から書き出しまで確認できます。サンプルのコメントは表示言語に合わせ、日本語の説明文も読みやすくしました。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_tune,
                titleEn = "Sumi Theme",
                titleJa = "Sumiテーマを追加",
                descEn = "Choose Sumi in Settings for charcoal tones, warm paper colors, and terracotta accents.",
                descJa = "墨色と生成りに朱色を合わせたSumiテーマを追加しました。設定から選べます。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_history,
                titleEn = "First Launch After Updating",
                titleJa = "更新後の初回起動について",
                descEn = "This update opens Palette and switches to the light theme with code wrapping off once. Your works are kept. Change these options in Settings; later launches keep your choices.",
                descJa = "今回の更新後は、初回だけPaletteを開き、ライトテーマ・コードの折り返しオフに切り替えます。自分の作品は残ります。設定から変更でき、その後は選んだ設定を引き継ぎます。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_camera,
                titleEn = "Capture and Share",
                titleJa = "画像・録画の共有について",
                descEn = "The share-card button is temporarily unavailable. PNG export, MP4/GIF recording, and sharing saved media remain available.",
                descJa = "シェアカードのボタンを一時的に外しました。PNGの書き出し、MP4・GIFの録画、保存した画像や録画の共有は引き続き使えます。"
            )
        )
    ),
    ReleaseNote(
        versionName = "2.2.2",
        versionCode = 29,
        titleEn = "What's New in v2.2.2",
        titleJa = "v2.2.2 の新機能",
        features = listOf(
            ReleaseFeature(
                iconRes = R.drawable.ic_tune,
                titleEn = "Live Parameters Button",
                titleJa = "パラメータボタンの独立",
                descEn = "Access sketch parameters directly from the preview bar with a live count badge indicating adjustable inputs.",
                descJa = "プレビューバーからパラメータ調整を直接開けます。パラメータ数もバッジに表示され、その場で更新されます。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_error_jump,
                titleEn = "Gutter Error Details",
                titleJa = "行番号エラー表示 & 詳細確認",
                descEn = "Error lines are highlighted in the gutter. Tap any line number with an error to immediately inspect the issue.",
                descJa = "エラーがある行の行番号を強調表示します。行番号をタップすると、エラーメッセージの詳細をその場で確認できます。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_code,
                titleEn = "Smoother Editor Highlighting",
                titleJa = "高速・安定したコードハイライト",
                descEn = "Enjoy flicker-free editing with incremental syntax caching and responsive spring-based panel animations.",
                descJa = "キャッシュを使って、入力中のハイライトのちらつきを抑えました。各種パネルの開閉も、滑らかなスプリングアニメーションに変更しました。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_camera,
                titleEn = "WebView & Media Tuning",
                titleJa = "動画・キャンバス描画の最適化",
                descEn = "Resolved WebView video poster issues and accelerated canvas pixel operations for camera and generative media.",
                descJa = "WebViewの動画エラーを防ぐようにし、カメラや画像処理を使う作品の描画性能を改善しました。"
            )
        )
    ),
    ReleaseNote(
        versionName = "2.2.1",
        versionCode = 28,
        titleEn = "What's New in v2.2.1",
        titleJa = "v2.2.1 の新機能",
        features = listOf(
            ReleaseFeature(
                iconRes = R.drawable.ic_folder_code,
                titleEn = "Folders & Organization",
                titleJa = "作品フォルダー機能",
                descEn = "Organize user works with 1-level folders. Create, rename, move, and drag to reorder folders effortlessly.",
                descJa = "1階層のフォルダーで作品を分類・整理できます。フォルダーの作成・名前変更・移動や、ドラッグでの並べ替えに対応しました。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_tune,
                titleEn = "Protected Official Samples",
                titleJa = "公式サンプルの保護・刷新",
                descEn = "Official samples are kept safe in a read-only section. Freely test parameters and copy anytime to edit.",
                descJa = "公式サンプルの原本を保護しました。パラメータを自由に調整して試せます。コピーすれば、自分用に編集できます。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_search,
                titleEn = "Inline Search & Replace",
                titleJa = "行内 検索・置換バー",
                descEn = "A compact search and replace bar directly above the keyboard with match count and highlighting.",
                descJa = "キーボードのすぐ上に小さな検索バーを表示します。一致件数の表示・強調表示・置換に対応しました。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_rename,
                titleEn = "Asset Rename & Refactoring",
                titleJa = "素材名と参照コードの一括置換",
                descEn = "Rename project assets with automatic updates to code references across your project files.",
                descJa = "画像・音声などの素材名を変更するときに、コード内で参照しているパスの文字列も、安全にまとめて置換できます。"
            )
        )
    ),
    ReleaseNote(
        versionName = "2.2.0",
        versionCode = 27,
        titleEn = "What's New in v2.2.0",
        titleJa = "v2.2.0 の新機能",
        features = listOf(
            ReleaseFeature(
                iconRes = R.drawable.ic_code,
                titleEn = "WebGPU Support",
                titleJa = "WebGPU サポート",
                descEn = "Experience next-generation high-performance graphics on compatible devices with p5.js WebGPU mode.",
                descJa = "p5.jsのWebGPUモードに対応しました。対応端末では、高性能なグラフィックス描画を楽しめます。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_camera,
                titleEn = "Device Camera & Microphone",
                titleJa = "カメラ・マイク対応",
                descEn = "Build reactive sketches using live camera video feeds and real-time audio analysis with new Camera & Microphone samples.",
                descJa = "端末のカメラ映像やマイク入力と連動する作品を作れるようになりました。Camera・Microphoneサンプルも追加しました。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_sort,
                titleEn = "Refreshed Selection UI",
                titleJa = "選択UIの刷新",
                descEn = "A cleaner work gallery layout, revamped sort menus, and smoother dialog interactions for effortless navigation.",
                descJa = "作品一覧やソートメニューのレイアウトを刷新し、操作性と視認性が向上しました。"
            ),
            ReleaseFeature(
                iconRes = R.drawable.ic_tune,
                titleEn = "Stabilized Audio Analysis",
                titleJa = "オーディオ解析の安定化",
                descEn = "Added new sample sketches to explore and showcase newly introduced features.",
                descJa = "新機能を試せるサンプル作品を追加しました。"
            )
        )
    )
)

@Composable
internal fun ReleaseNotesDialog(
    note: ReleaseNote = APP_RELEASE_NOTES.first(),
    language: String = "system",
    onDismiss: () -> Unit,
    windowSetup: @Composable () -> Unit = {}
) {
    windowSetup()
    val colors = MaterialTheme.colorScheme
    val systemLanguage = ConfigurationCompat.getLocales(LocalConfiguration.current)[0]?.language
    val isJa = language == "ja" || (language == "system" && systemLanguage == "ja")
    var selectedIndex by rememberSaveable(note.versionCode) {
        mutableIntStateOf(APP_RELEASE_NOTES.indexOf(note).coerceAtLeast(0))
    }
    val currentNote = APP_RELEASE_NOTES.getOrElse(selectedIndex) { note }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .fillMaxHeight(0.85f),
            shape = UNIT_SHAPE,
            color = colors.surface,
            contentColor = colors.onSurface,
            border = BorderStroke(UNIT_BORDER_WIDTH, colors.outlineVariant),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp)
            ) {
                // Header
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(colors.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_history),
                            contentDescription = null,
                            tint = colors.onPrimaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isJa) currentNote.titleJa else currentNote.titleEn,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.onSurface
                        )
                        Text(
                            text = if (isJa) "最新のアップデートと変更履歴" else "Updates and version history",
                            fontSize = 12.sp,
                            color = colors.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_close),
                            contentDescription = "Close",
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Version selector chips
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(APP_RELEASE_NOTES) { index, item ->
                        FilterChip(
                            selected = selectedIndex == index,
                            onClick = { selectedIndex = index },
                            label = {
                                Text(
                                    text = "v${item.versionName}",
                                    fontWeight = if (selectedIndex == index) FontWeight.SemiBold else FontWeight.Normal
                                )
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = colors.outlineVariant, thickness = 1.dp)
                Spacer(modifier = Modifier.height(12.dp))

                // Feature List
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(currentNote.features) { feature ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.surfaceContainerHigh)
                                .padding(14.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(colors.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    painter = painterResource(feature.iconRes),
                                    contentDescription = null,
                                    tint = colors.onPrimaryContainer,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isJa) feature.titleJa else feature.titleEn,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onSurface
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = if (isJa) feature.descJa else feature.descEn,
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Footer Action
                Button(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp),
                    shape = UNIT_CONTROL_SHAPE,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = colors.onPrimary
                    )
                ) {
                    Text(
                        text = if (isJa) "はじめる" else "Get Started",
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                }
            }
        }
    }
}
