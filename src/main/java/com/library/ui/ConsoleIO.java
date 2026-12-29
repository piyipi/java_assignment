package com.library.ui;

/**
 * 控制台输入输出抽象。
 *
 * <p>UI 层只依赖该接口而不直接绑定 {@code System.in}/{@code System.out}，
 * 便于通过脚本化输入与内存输出测试完整交互流程。</p>
 */
public interface ConsoleIO {

    /**
     * 显示提示并读取一行输入。
     *
     * @param prompt 提示文本，可为 {@code null} 或空串
     * @return 读取到的行（不包含换行），输入结束时返回 {@code null}
     */
    String readLine(String prompt);

    /**
     * 输出文本（不追加换行）并刷新。
     *
     * @param text 文本，{@code null} 按空串处理
     */
    void print(String text);

    /**
     * 输出文本并追加换行，随后刷新。
     *
     * @param text 文本，{@code null} 按空串处理
     */
    void println(String text);

    /**
     * 输出一个空行并刷新。
     */
    void println();
}
