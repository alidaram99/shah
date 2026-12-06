# Chess piece assets: provenance

Date of download and conversion: 2026-12-06

Upstream: lichess-org/lila, commit `2d17a3c311480ba8a37afbe0bbf488bc31563453`
(https://github.com/lichess-org/lila/tree/2d17a3c311480ba8a37afbe0bbf488bc31563453).

| Set | Licence (as used by Shah) | Author | Licence file |
|---|---|---|---|
| cburnett | GPL-2.0-or-later | Colin M.L. Burnett | [cburnett/LICENSE.txt](cburnett/LICENSE.txt) |
| merida | GPL-2.0-or-later | Armando Hernandez Marroquin | [merida/LICENSE.txt](merida/LICENSE.txt) |

GPL-2.0 text: https://www.gnu.org/licenses/old-licenses/gpl-2.0.txt

lila `COPYING.md` at this commit (SHA-256 of the file `7f859c4ebb2a12d701110c5d0eb5f150881938bf16e0c8132863cbd5c27bd92d`) contains these exact lines:

```
public/piece/cburnett | [Colin M.L. Burnett](https://en.wikipedia.org/wiki/User:Cburnett) | [GPLv2+](https://www.gnu.org/licenses/gpl-2.0.txt)
public/piece/merida | Armando Hernandez Marroquin | [GPLv2+](https://www.gnu.org/licenses/gpl-2.0.txt)
```

## Conversion

Each SVG was converted with [`tools/svg2vd.py`](tools/svg2vd.py). It uses only the Python standard library.
This is the same script that produced the XMLs in res/drawable. To regenerate (Python 3.11):

```sh
python -I third_party/pieces/tools/svg2vd.py --batch <dir with cburnett SVGs> core/designsystem/src/main/res/drawable \
    --set cburnett --author "Colin M.L. Burnett" --license GPL-2.0-or-later \
    --source-base https://raw.githubusercontent.com/lichess-org/lila/2d17a3c311480ba8a37afbe0bbf488bc31563453/public/piece/cburnett
python -I third_party/pieces/tools/svg2vd.py --batch <dir with merida SVGs> core/designsystem/src/main/res/drawable \
    --set merida --author "Armando Hernandez Marroquin" --license GPL-2.0-or-later \
    --source-base https://raw.githubusercontent.com/lichess-org/lila/2d17a3c311480ba8a37afbe0bbf488bc31563453/public/piece/merida
```

What the conversion does:
- One `<path>` per SVG shape element. `<circle>` elements (cburnett bQ) become two-arc paths.
- Path data keeps the original commands and numbers. The only change is normalised separators and explicit leading zeros.
  None of these SVGs has a `transform`, so nothing was baked into coordinates.
- Inherited `<g>`/`<svg>` presentation attributes are resolved onto each path: fill, stroke, width, cap, join and fill-rule.
  `evenodd` becomes `android:fillType="evenOdd"`.
  SVG's implicit default black fill is written out explicitly.
- merida: the `url(#a)` userSpaceOnUse linear gradients (white to transparent white) are kept
  as inline `aapt:attr` `<gradient>` elements in viewport coordinates.
  The `gradientTransform` in merida wP is mapped exactly onto new start/end points.
- Dropped (no visual effect): root `style="color-scheme:light only"`, `width`/`height`
  (replaced by 45dp), `clip-rule` (no clip paths), `image-rendering`, `shape-rendering` and `text-rendering`.
- Viewports: cburnett 45x45 and merida 50x50 (the SVG viewBox), both shown at 45dp x 45dp.

Check: every output and its SVG were rendered with the same engine (Microsoft Edge headless, Skia) at 256 px.
The output was rendered after an independent VectorDrawable-to-SVG re-encoding.
Every pixel differs by at most 33/255. The largest values are anti-aliasing on cburnett bQ circle edges;
merida's maximum is 1/255.

## Files

| Output (res/drawable) | Source URL | Source SVG SHA-256 | Output XML SHA-256 |
|---|---|---|---|
| `piece_cburnett_wk.xml` | https://raw.githubusercontent.com/lichess-org/lila/2d17a3c311480ba8a37afbe0bbf488bc31563453/public/piece/cburnett/wK.svg | `09837f1f99dae2d05c2a0bfb5ce0fb9f37a95b124de44f428a08ae18d7b7c557` | `3511e4d47b1a905503fba9c9ac6c4e2532de17de339235f104f4866f4b5e0633` |
| `piece_cburnett_wq.xml` | https://raw.githubusercontent.com/lichess-org/lila/2d17a3c311480ba8a37afbe0bbf488bc31563453/public/piece/cburnett/wQ.svg | `9c0a960b360e08cea48eedab54e852107145de289b81a82fe27942045e2ab665` | `cc3f63ad8a79e65dacfd727a232084eec5c642bc685bb5b6b4242b7f13a0e088` |
| `piece_cburnett_wr.xml` | https://raw.githubusercontent.com/lichess-org/lila/2d17a3c311480ba8a37afbe0bbf488bc31563453/public/piece/cburnett/wR.svg | `05746153e11de3ff4a43d6725f704e226e5d5b49c6ff170ed598d3e9883f2cd5` | `e69ecf49a8b9107cf6a78aa445f32508bdc7aad4099d9baeececdf8e6626bdcf` |
| `piece_cburnett_wb.xml` | https://raw.githubusercontent.com/lichess-org/lila/2d17a3c311480ba8a37afbe0bbf488bc31563453/public/piece/cburnett/wB.svg | `8bf4f38cc170686775f81158934301942b07e3f1162e76c6305e76d66aaa0910` | `335d0026c5e91e8fa115fc20103f18452886b02310b77532f8e221d9741f110d` |
| `piece_cburnett_wn.xml` | https://raw.githubusercontent.com/lichess-org/lila/2d17a3c311480ba8a37afbe0bbf488bc31563453/public/piece/cburnett/wN.svg | `43d8bed9cd40836335072a20f52d30237e6e2cbe304ffb13e258fa1d576c156a` | `d7ebfba32a590a75210026eb3d8a1b1a027c863a820c6d1c071146daf105a476` |
| `piece_cburnett_wp.xml` | https://raw.githubusercontent.com/lichess-org/lila/2d17a3c311480ba8a37afbe0bbf488bc31563453/public/piece/cburnett/wP.svg | `a8bd79f344ea69a577cdd7b11cbab7bbebfc157cce01c6d29b8f2edf1c44068e` | `ecf5bab5c6f22a5a1a85558cf1ff447b11e6e776c6c06773ded805015df4c8a7` |
| `piece_cburnett_bk.xml` | https://raw.githubusercontent.com/lichess-org/lila/2d17a3c311480ba8a37afbe0bbf488bc31563453/public/piece/cburnett/bK.svg | `2dc3caba39a67a707ebc27f4e41b727dd5252f4f49da695fc15cc2589dd92a47` | `a7eaeea822f712a582a091df9c9398b7312096b7392f71124b8b16e7c598d7e1` |
| `piece_cburnett_bq.xml` | https://raw.githubusercontent.com/lichess-org/lila/2d17a3c311480ba8a37afbe0bbf488bc31563453/public/piece/cburnett/bQ.svg | `2d0162d1fe776ac5a4d307d4f6e5960804273edc0d3743f1c97a158f5a64c4b1` | `4cf76e1ccd986e5f23c28a2c627930242c7581d7ff1c2310964e3ee2cbe4100e` |
| `piece_cburnett_br.xml` | https://raw.githubusercontent.com/lichess-org/lila/2d17a3c311480ba8a37afbe0bbf488bc31563453/public/piece/cburnett/bR.svg | `5928b86919ae815f5d35dea8a25f5a84c3f8839468a137e429d42f618185cbcd` | `b4431180943c5f2b6c4156b24d716abc9a126540d5bc065bf88bd0e4b08b0015` |
| `piece_cburnett_bb.xml` | https://raw.githubusercontent.com/lichess-org/lila/2d17a3c311480ba8a37afbe0bbf488bc31563453/public/piece/cburnett/bB.svg | `48ff9dba84dae861b1a81ac58f4647e05cee8a827acad1618bf11beaedcce60d` | `71e3f9fda5c76e6077bec33e6bdbc260c8054759db05a6d226eceac8f017a1f1` |
| `piece_cburnett_bn.xml` | https://raw.githubusercontent.com/lichess-org/lila/2d17a3c311480ba8a37afbe0bbf488bc31563453/public/piece/cburnett/bN.svg | `72e1565fbc9024015dcb6ee28d918c876523119f6f552c0a40d3118c13a67e13` | `5aed4ab3fbaefe362660cfd540052cbb61ea955a546d961be2dd8887597fbb37` |
| `piece_cburnett_bp.xml` | https://raw.githubusercontent.com/lichess-org/lila/2d17a3c311480ba8a37afbe0bbf488bc31563453/public/piece/cburnett/bP.svg | `93e11e46deceff0768211a28df3e39c6d3427aa172bdb5e3928b025bd2858587` | `eec5848c8bfa3c22ceeb01be999baf379899ad6038b49433a3e850a344ff919a` |
| `piece_merida_wk.xml` | https://raw.githubusercontent.com/lichess-org/lila/2d17a3c311480ba8a37afbe0bbf488bc31563453/public/piece/merida/wK.svg | `3d029fd614be242e2281c3e308ffb10167880496b31d7b3eb4bd94b4423e8ac6` | `19d9b4e8df4371009998d760059644bb28f5e9e7622d95b9abc459476a1213d8` |
| `piece_merida_wq.xml` | https://raw.githubusercontent.com/lichess-org/lila/2d17a3c311480ba8a37afbe0bbf488bc31563453/public/piece/merida/wQ.svg | `af2097f7174a0a02ed33c62cede5ed85b96c2a01e4802ce1dd38215330858a3a` | `e3566c8685a709185be8a19bb5edf009023a40028b7b06c9e5cf5018217624f1` |
| `piece_merida_wr.xml` | https://raw.githubusercontent.com/lichess-org/lila/2d17a3c311480ba8a37afbe0bbf488bc31563453/public/piece/merida/wR.svg | `e278fefe31910848aed6fa378ccc2d366db843aeb3fdeba5ec0635fea0e0616b` | `0c465fbcd9a7ced157ad0a9fc88e6bbc1622fd9574bb7cdc6b5f21f0c099adaf` |
| `piece_merida_wb.xml` | https://raw.githubusercontent.com/lichess-org/lila/2d17a3c311480ba8a37afbe0bbf488bc31563453/public/piece/merida/wB.svg | `6de6976b55afe25791ddb0cc70cace85dc410253f43a4b7b87db1bd8ad0e01d4` | `f31fc11527170da109fc68c62f30c8d8e86fc66ec22acb80420b8fb805a76cc8` |
| `piece_merida_wn.xml` | https://raw.githubusercontent.com/lichess-org/lila/2d17a3c311480ba8a37afbe0bbf488bc31563453/public/piece/merida/wN.svg | `081d2ca7d7a168fc84b292326923a9086a3178db028b564c70f8eab8a96eaa01` | `7f31e852c4e2c68f409759e026f368bdf06018df67fed35057a8438c2f0d41ab` |
| `piece_merida_wp.xml` | https://raw.githubusercontent.com/lichess-org/lila/2d17a3c311480ba8a37afbe0bbf488bc31563453/public/piece/merida/wP.svg | `2d49d36334cd2836836ce7c25d63353222d10352b80d541bce77645e93707645` | `28b9beb0d5290edea5d5e9825e9164ad48e721968388119bafcd68c32c91c5af` |
| `piece_merida_bk.xml` | https://raw.githubusercontent.com/lichess-org/lila/2d17a3c311480ba8a37afbe0bbf488bc31563453/public/piece/merida/bK.svg | `6838fd128b1f2fc4f483e5a16cccf59848b0923c95ac75e3894f41eb1b3b2797` | `d670a64dfcfd22a5696e238c4a6dba549d31be253b45399d5a13dedfe1393818` |
| `piece_merida_bq.xml` | https://raw.githubusercontent.com/lichess-org/lila/2d17a3c311480ba8a37afbe0bbf488bc31563453/public/piece/merida/bQ.svg | `5c5bf0da5453c6fef7bb3df00d94f28b86a22a38bd63988949d391f58d7f2516` | `a837d72f3d0f816ae43f1a37369c2555999f5722b14344adfe7734386771ba25` |
| `piece_merida_br.xml` | https://raw.githubusercontent.com/lichess-org/lila/2d17a3c311480ba8a37afbe0bbf488bc31563453/public/piece/merida/bR.svg | `e76c948d92145b5e43f6e84c35481465cbb2271047ef568ac5dbb1ce1527cebe` | `1c6bf061a7327a24fb7cb4064f51d9de7fd7540eeea10b77a133f3303ae29d08` |
| `piece_merida_bb.xml` | https://raw.githubusercontent.com/lichess-org/lila/2d17a3c311480ba8a37afbe0bbf488bc31563453/public/piece/merida/bB.svg | `5fd6779102126554c70f5ed99232008386a4dbb4913e10f88e6e2f4185750c4e` | `5de2dae3e91db9fcd3a8b086761a255f167de984bb2dfb9b1f42bc396c85073f` |
| `piece_merida_bn.xml` | https://raw.githubusercontent.com/lichess-org/lila/2d17a3c311480ba8a37afbe0bbf488bc31563453/public/piece/merida/bN.svg | `16068e0d7f8bf3de6aa92d4577867f60b19a3e3507006cfdf619c515b8e8cc1e` | `324cf853579da17de76274991c8d72e0ea1d27d0219bcbdbb6966cae709ac9f2` |
| `piece_merida_bp.xml` | https://raw.githubusercontent.com/lichess-org/lila/2d17a3c311480ba8a37afbe0bbf488bc31563453/public/piece/merida/bP.svg | `09fe0648e683e4f2b24e39164644ae54db7ef5f61122dcb0c7ee927975b7a7c2` | `8463839d66f8762917fe9f8bb53d767829fa347be31b57df7215001456c442e9` |
