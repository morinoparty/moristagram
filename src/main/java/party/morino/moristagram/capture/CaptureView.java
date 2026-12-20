/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.capture;

import java.net.URI;
import java.util.UUID;

/** プレイヤーへの表示。 */
public interface CaptureView {
    /** チャットに、投稿のボタンを出す。 */
    void showPostButton(UUID captureId);

    /** チャットに、理由を 1 行出す。 */
    void showReason(Reason reason);

    /** トースト通知で、理由を 1 行出す。 */
    void showReasonAsToast(Reason reason);

    void showBusy();

    /** チャットに、投稿画面のリンクを出す。 */
    void showLink(URI url);

    /**
     * リンクを開くかどうかの確認画面を、今の画面の上に出す。
     * 今の画面を替えると作業を損なう場合 (看板の編集やコンテナの画面など) は、その画面が閉じるまで待ってから出す。
     */
    void confirmLink(URI url);
}
