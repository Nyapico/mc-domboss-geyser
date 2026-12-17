# domboss-geyser

Geyser 拡張（Geyser 2.12.1 で確認）。Minestom のボス台（domboss-server 0.6.0〜）のボスを、統合版では
Blockbench モデルの独自エンティティ `studiodom:boss_<モデル>` として見せる。アニメーションは統合版パックの
animation controller がクライアントの手元で再生する。

## 仕組み

使うのは Geyser の**公開 API だけ**（内部クラス・パケット翻訳への差し込みは使わない。Geyser の版が上がっても
壊れにくくするため）。

| 時 | API | すること |
|---|---|---|
| 起動 | `GeyserPreInitializeEvent` | `extensions/dombossgeyser/models.txt` を読む |
| 起動 | `GeyserDefineEntitiesEvent` | モデルごとに `CustomEntityDefinition` `studiodom:boss_<m>` を登録 |
| 起動 | `GeyserDefineEntityPropertiesEvent` | 各エンティティに int プロパティ `studiodom:anim`（0〜3×アニメーション数）|
| 生成 | `ServerSpawnEntityEvent` | UUID が `5344424d-`（SDBM）→ 定義をそのモデルに差し替え |
| 生成 | `ServerSpawnEntityEvent` | `minecraft:marker` で UUID が `53444241-`（SDBA）→ 生成を取り消し、芯の `studiodom:anim` を更新 |

なぜこの伝え方か: 拡張が公開 API で受け取れるボス台からの情報は、生成パケットの **entity id・UUID・種類**
だけ（メタデータやプラグインメッセージを受ける公開イベントは無い）。プラグインメッセージを Velocity 側で受ける
方法は、Velocity と Geyser の処理順がずれて「まだ居ない entity」に当たるうえ別プラグインが要る。生成パケットなら
同じ流れの中で芯の生成の後に必ず届く。

### 形式（版 1。domboss-server の `bedrock/BedrockCodes.java` と同じ）

- 芯の UUID: `5344424d-HHHH-HHHH-rrrr-rrrrrrrrrrrr`。H = モデル名（UTF-8）の FNV-1a 32bit。
  例 `test_golem` → `ac159dd6`
- 合図の UUID: `53444241-EEEE-EEEE-VVVV-VVVVSSSSSSSS`。E = 芯の Java の entity id、V = 値、S = 連番。
  例 entity 1234・値 7・連番 42 → `53444241-0000-04d2-0000-00070000002a`
- 値: 0 = 無し。名前順で i 番目（0 始まり）のアニメーションの繰り返し = `1+3i`、1回再生 = `2+3i` / `3+3i`（交互）。
  `test_golem`（idle, slam, walk）: idle=1、slam=5/6、walk=7
- `models.txt`: `<モデル> <アニメーション名をカンマ区切り（名前順）>`。BedrockPackBuilder が書く

models.txt に無いモデルのボスは、バニラの姿（定義の `entity:`）のまま見える（ログに 1 回警告）。値が範囲外なら
無視して 1 回警告（models.txt が古い）。

## ビルド

```
bash build.sh <Geyser-Velocity.jar>     # → dist/domboss-geyser-<版>.jar（クラスは BUILD_OUT、既定 $TMPDIR/domboss-geyser-build）
```

Geyser の jar に対して javac するだけ（何も同梱しない）。`api: 2.12.0`。

## 本番への入れ方（proxy の再起動が要る）

1. 統合版パックを作って検査する（domboss-server の docs/skills.md「統合版」）:
   `BedrockPackBuilder models/ out/` → `check_bedrock_pack.py out/domboss-bedrock.mcpack --models-txt out/models.txt
   --against <配布中の packs/pack.zip> --against <packs/GeyserDisplayEntityPack.mcpack>` が OK
2. `out/domboss-bedrock.mcpack` を `plugins/Geyser-Velocity/packs/` に**足す**（配布中の pack.zip は触らない。
   置いた後に pack.zip の sha1 が変わっていないことを確かめる）
3. `dist/domboss-geyser-0.1.0.jar` を `plugins/Geyser-Velocity/extensions/`、`out/models.txt` を
   `plugins/Geyser-Velocity/extensions/dombossgeyser/models.txt` に置く
4. proxy を再起動。ログに `[dombossgeyser] models: …` と `registered N boss entities`
5. ボス台を domboss-server 0.6.0 に

戻し方: 2 と 3 で置いたものを外して proxy を再起動。

## 気をつけること

- GeyserDisplayEntity（GDE）とは別の種類（芯と marker）しか触らないので共存する（試験台で両方入れて確認）
- 見た目（向き・補間・テクスチャ）は本物の統合版クライアントでしか確かめられない。bot で確かめたのは
  パケット（独自エンティティの生成・プロパティの値・骨の Display が来ないこと・当たり判定）まで
- Geyser の版を上げたら、試験台で `studiodom:boss_*` の生成とプロパティの更新が来るかを見る
