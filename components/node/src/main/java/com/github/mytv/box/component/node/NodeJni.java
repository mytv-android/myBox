package com.github.mytv.box.component.node;

import java.io.File;

/**
 * libnode 的 JNI 绑定：`libmyboxnode.so`（components/node 里的 node_jni.cpp）把 {@link #start} 转成
 * `node::Start(argc, argv)`。三个原生库都在宿主解压出来的组件目录里，按依赖顺序用绝对路径加载。
 */
final class NodeJni {

    private static boolean loaded;

    private NodeJni() {
    }

    static synchronized void load(File libDir) {
        if (loaded) return;
        // libnode.so 依赖 libc++_shared.so；宿主里可能已经加载过别的副本，重复加载失败就沿用已有的
        File cxx = new File(libDir, "libc++_shared.so");
        if (cxx.isFile()) {
            try {
                System.load(cxx.getAbsolutePath());
            } catch (UnsatisfiedLinkError ignored) {
                // 已由宿主或其它组件加载
            }
        }
        System.load(new File(libDir, "libnode.so").getAbsolutePath());
        System.load(new File(libDir, "libmyboxnode.so").getAbsolutePath());
        loaded = true;
    }

    /** 阻塞：跑 Node 事件循环，直到进程退出。一个进程只能调用一次。 */
    static native int start(String[] args);
}
