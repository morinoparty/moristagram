/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.shader;

import java.util.function.Supplier;
import net.irisshaders.iris.Iris;
import net.irisshaders.iris.api.v0.IrisApi;
import net.irisshaders.iris.shaderpack.ShaderPack;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Iris を呼ぶ唯一のクラス。Iris が入っているときだけ使う。 */
public final class IrisShaders {
    private static final Logger LOG = LoggerFactory.getLogger(IrisShaders.class);

    private IrisShaders() {
    }

    public static ShaderInfo read() {
        Boolean inUse = attempt(() -> IrisApi.getInstance().isShaderPackInUse());
        if (inUse == null) {
            return ShaderInfo.UNKNOWN;
        }
        if (!inUse) {
            return ShaderInfo.OFF;
        }
        // 公開 API ではパック名を取れないので、内部のクラスを使う。
        // メソッド参照にすると attempt の外でリンクされ、LinkageError を捕まえられないため、ラムダ式で書く
        return ShaderInfo.on(
            attempt(() -> Iris.getCurrentPackName()),
            attempt(() -> Iris.getCurrentPack().map((ShaderPack pack) -> pack.getProfileInfo()).orElse(null)));
    }

    private static <T> @Nullable T attempt(Supplier<@Nullable T> getter) {
        try {
            return getter.get();
        } catch (LinkageError | RuntimeException e) {
            LOG.warn("Failed to read the shader state from Iris", e);
            return null;
        }
    }
}
