/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.capture;

/** 投稿画面をどこで開くか。押したボタンで決まる (設計の 4.8)。 */
public enum Destination {
    /** この PC のブラウザ。送信が終わったら、リンクの確認画面を出す。 */
    BROWSER,
    /** スマホ。送信が終わったら、HUD に QR コードを出す。 */
    PHONE
}
