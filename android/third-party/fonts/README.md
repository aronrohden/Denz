# Bundled fonts: provenance

Both fonts are licensed under the SIL Open Font License 1.1. The licence texts are in this folder
(`Fraunces-OFL.txt`, `Inter-OFL.txt`).

| Shipped file | Source | Version (name table) | SHA-256 |
|---|---|---|---|
| `app/src/main/res/font/fraunces.ttf` | `https://github.com/google/fonts/blob/main/ofl/fraunces/Fraunces%5BSOFT,WONK,opsz,wght%5D.ttf` | `Version 1.000;[b76b70a41]` | `177FF6C0F14E5550A3C624247CD1189611D4EB65D000B14944C63D967958ABBB` |
| `app/src/main/res/font/inter.ttf` | `https://github.com/google/fonts/blob/main/ofl/inter/Inter%5Bopsz,wght%5D.ttf` | `Version 4.001;git-66647c0bb` | `29160A80FF49DDCAB2C97711247E08B1FAB27A484A329CE8B813D820DC559031` |

The source paths above are the google/fonts files whose SHA-256 equals the shipped files (checked
2026-12-16 against `main`). The original download URL was not recorded when the files were added, so
this match is how the source was established. At that check the last google/fonts commits touching the
folders were `4024282d9b0cffcdb8e3024560862746178d741f` (`ofl/fraunces`) and
`dbfdcd6cf817c18d0ea706577a40d9c490f2d821` (`ofl/inter`); the files are not pinned to those commits.
Upstream projects: <https://github.com/undercasetype/Fraunces> and <https://github.com/rsms/inter>.

## Deviation

The full variable fonts are bundled instead of per-weight static files (1.2 MB in total: Fraunces
360,440 bytes, Inter 876,576 bytes).

## Open item

The OFL notices are kept only in this folder. Showing them inside the app is deferred to the
About/licences screen of the `local-user-settings` change. It is not done yet.
