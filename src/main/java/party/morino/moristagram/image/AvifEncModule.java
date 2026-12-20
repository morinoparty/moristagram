/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.image;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import party.morino.moristagram.image.wasm.AvifEnc;
import run.endive.runtime.ByteArrayMemory;
import run.endive.runtime.HostFunction;
import run.endive.runtime.ImportValues;
import run.endive.runtime.Instance;
import run.endive.runtime.Memory;
import run.endive.runtime.WasmFunctionHandle;
import run.endive.wasm.WasmModule;
import run.endive.wasm.types.FunctionImport;
import run.endive.wasm.types.FunctionType;

/**
 * avif_enc.wasm のインスタンス 1 つ。ブラウザで avif_enc.js がしている橋渡しを、変換に要る分だけ行う。
 *
 * <p>import と export の名前は、@jsquash/avif 2.1.1 のビルドで短縮されたもの。
 * wasm の版を変えたら、その版の avif_enc.js にある wasmImports と wasmExports に合わせて直す。
 */
final class AvifEncModule {
    private static final String CALL_CTORS = "Q";
    private static final String MALLOC = "S";
    private static final String SET_THREW = "V";
    private static final String STACK_RESTORE = "W";
    private static final String STACK_GET_CURRENT = "X";

    /** 最も速い設定。JVM では遅い設定にすると数倍の時間がかかり、大きさは数 % しか変わらない。 */
    private static final long SPEED = 10;
    private static final long SUBSAMPLE_420 = 1;
    /** Uint8Array.new の戻り値の代わり。wasm はこの値を返すだけで、中身を見ない。 */
    private static final double RESULT_HANDLE = 5;

    private final Instance instance;
    private final Map<String, Setter> optionSetters = new HashMap<>();
    private int optionsConstructor;
    private int encodeInvoker;
    private int encodeFunction;
    private byte @Nullable [] result;

    /** AvifOptions の 1 項目に値を入れる関数。 */
    private record Setter(int function, long context) {
    }

    /** C の longjmp。libaom がエラーの処理に使う。 */
    private static final class LongJump extends RuntimeException {
        LongJump() {
            super(null, null, false, false);
        }
    }

    AvifEncModule() {
        WasmModule module = AvifEnc.load();
        ImportValues.Builder imports = ImportValues.builder();
        for (int i = 0; i < module.importSection().importCount(); i++) {
            FunctionImport function = (FunctionImport) module.importSection().getImport(i);
            FunctionType type = (FunctionType) module.typeSection().getType(function.typeIndex());
            imports.addFunction(new HostFunction(function.module(), function.name(), type, hostFunction(function.name(), type)));
        }
        instance = Instance.builder(module)
            .withImportValues(imports.build())
            .withMachineFactory(AvifEnc::create)
            .withMemoryFactory(ByteArrayMemory::new)
            .withStart(false)
            .build();
        // この中で、下の登録用の import が呼ばれる
        export(CALL_CTORS);
    }

    /** 失敗したら null を返す。確保したメモリーは、インスタンスごと捨てるので解放しない。 */
    byte @Nullable [] encode(byte[] rgba, int width, int height, int quality) {
        Memory memory = instance.memory();
        // std::string は、長さ、中身、終端の 0 の順に並べて渡す
        int buffer = (int) export(MALLOC, rgba.length + 5L)[0];
        memory.writeI32(buffer, rgba.length);
        memory.write(buffer + 4, rgba);

        int options = (int) callTable(optionsConstructor)[0];
        Map<String, Long> values = Map.of(
            "quality", (long) quality, "qualityAlpha", -1L, "speed", SPEED, "subsample", SUBSAMPLE_420, "bitDepth", 8L);
        optionSetters.forEach((name, setter) ->
            callTable(setter.function(), setter.context(), options, values.getOrDefault(name, 0L)));

        result = null;
        callTable(encodeInvoker, encodeFunction, buffer, width, height, options);
        return result;
    }

    private WasmFunctionHandle hostFunction(String name, FunctionType type) {
        long[] zero = type.returns().isEmpty() ? null : new long[] {0};
        return switch (name) {
            // invoke_*: longjmp を捕まえながら関数を呼ぶ
            case "a", "d", "e", "g", "h", "l", "m", "n", "x", "y", "z" -> (caller, args) -> {
                long stack = export(STACK_GET_CURRENT)[0];
                try {
                    return callTable((int) args[0], Arrays.copyOfRange(args, 1, args.length));
                } catch (LongJump e) {
                    export(STACK_RESTORE, stack);
                    export(SET_THREW, 1, 0);
                    return zero;
                }
            };
            // _emscripten_throw_longjmp
            case "B" -> (caller, args) -> {
                throw new LongJump();
            };
            // _emscripten_resize_heap。何度も広げずに済むように、少なくとも今の 2 割を足す
            case "C" -> (caller, args) -> {
                Memory memory = instance.memory();
                int pages = Math.ceilDiv((int) args[0], Memory.PAGE_SIZE);
                int added = Math.max(pages - memory.pages(), memory.pages() / 5);
                return new long[] {memory.grow(added) < 0 ? 0 : 1};
            };
            // _emscripten_date_now
            case "I" -> (caller, args) -> new long[] {Double.doubleToRawLongBits(System.currentTimeMillis())};
            // _fd_write。標準エラー出力への診断を、書いたことにして捨てる
            case "D" -> (caller, args) -> {
                Memory memory = instance.memory();
                int written = 0;
                for (int i = 0; i < args[2]; i++) {
                    written += memory.readInt((int) args[1] + i * 8 + 4);
                }
                memory.writeI32((int) args[3], written);
                return zero;
            };
            // _embind_register_value_object(type, name, constructorSignature, constructor, ...)
            case "A" -> (caller, args) -> {
                optionsConstructor = (int) args[3];
                return zero;
            };
            // _embind_register_value_object_field(type, name, 取得用の 4 つ, 型, signature, setter, setterContext)
            case "k" -> (caller, args) -> {
                optionSetters.put(instance.memory().readCString((int) args[1]), new Setter((int) args[8], args[9]));
                return zero;
            };
            // _embind_register_function(name, argCount, argTypes, signature, invoker, function, ...)。関数は encode だけ
            case "t" -> (caller, args) -> {
                encodeInvoker = (int) args[4];
                encodeFunction = (int) args[5];
                return zero;
            };
            // _emval_get_global("Uint8Array") と _emval_get_method_caller。使う値は 1 種類なので、区別しない
            case "N", "K" -> (caller, args) -> new long[] {1};
            // _emval_call(caller, handle, destructors, args)。new Uint8Array(変換結果) に当たる
            case "L" -> (caller, args) -> {
                Memory memory = instance.memory();
                int length = memory.readInt((int) args[3]);
                int data = memory.readInt((int) args[3] + 4);
                result = memory.readBytes(data, length);
                return new long[] {Double.doubleToRawLongBits(RESULT_HANDLE)};
            };
            // 残りの _embind_register_* (型の登録)、_embind_finalize_value_object、_emval_decref、_emval_run_destructors
            case "b", "f", "i", "j", "q", "r", "s", "u", "w", "M", "H", "J" -> (caller, args) -> zero;
            // _abort、_emscripten_asm_const_int (不正な bitDepth)、ファイルの操作。正常な変換では呼ばれない
            case "c", "O", "o", "p", "v", "E", "F", "G" -> (caller, args) -> {
                throw new IllegalStateException("avif_enc.wasm called the unsupported import " + name);
            };
            default -> throw new IllegalStateException("avif_enc.wasm has an unknown import " + name);
        };
    }

    private long[] export(String name, long... args) {
        return instance.export(name).apply(args);
    }

    private long[] callTable(int index, long... args) {
        return instance.getMachine().call(instance.table(0).requiredRef(index), args);
    }
}
