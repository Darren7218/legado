/*
 * Copyright (c) 2005, Oracle and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Oracle designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Oracle, 500 Oracle Parkway, Redwood Shores, CA 94065 USA
 * or visit www.oracle.com if you need additional information or have any
 * questions.
 */
package com.script.rhino

import android.os.Build
import org.htmlunit.corejs.javascript.ClassShutter
import org.htmlunit.corejs.javascript.Context
import org.htmlunit.corejs.javascript.Scriptable
import org.htmlunit.corejs.javascript.VarScope
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.lang.reflect.Member
import java.net.DatagramSocket
import java.net.ServerSocket
import java.net.Socket
import java.net.URLConnection
import java.nio.file.FileSystem
import java.nio.file.Path
import java.util.Collections
import java.util.concurrent.Executor

/**
 * This class prevents script access to certain sensitive classes.
 * Note that this class checks over and above SecurityManager. i.e., although
 * a SecurityManager would pass, class shutter may still prevent access.
 *
 * @author A. Sundararajan
 * @since 1.6
 */
object RhinoClassShutter : ClassShutter {

    private val protectedClassNamesMatcher by lazy {
        listOf(
            "java.lang.Class",
            "java.lang.ClassLoader",
            "java.lang.Thread",
            "java.util.concurrent.Executors",
            "java.net.URLClassLoader",
            "java.net.HttpURLConnection",
            "java.net.Socket",
            "java.net.ServerSocket",
            "java.net.DatagramSocket",
            "java.lang.Runtime",
            "java.lang.ProcessBuilder",
            "java.lang.ProcessImpl",
            "java.lang.UNIXProcess",
            "java.io.File",
            "java.io.FileDescriptor",
            "java.io.FileInputStream",
            "java.io.FileOutputStream",
            "java.io.PrintStream",
            "java.io.FileReader",
            "java.io.FileWriter",
            "java.io.PrintWriter",
            "java.io.UnixFileSystem",
            "java.io.RandomAccessFile",
            "java.io.ObjectInputStream",
            "java.io.ObjectOutputStream",
            "java.security.AccessController",
            "java.nio.file.Paths",
            "java.nio.file.Files",
            "java.nio.file.FileSystems",
            "java.util.Formatter",
            "sun.misc.Unsafe",
            "android.content.Intent",
            "android.provider.Settings",
            "android.app.ActivityThread",
            "android.app.AppGlobals",
            "android.os.Looper",
            "android.os.Process",
            "android.os.FileUtils",

            "cn.hutool.core.lang.JarClassLoader",
            "cn.hutool.core.lang.Singleton",
            "cn.hutool.core.util.RuntimeUtil",
            "cn.hutool.core.util.ClassLoaderUtil",
            "cn.hutool.core.util.ReflectUtil",
            "cn.hutool.core.util.SerializeUtil",
            "cn.hutool.core.util.ClassUtil",
            "cn.hutool.core.util.ObjectUtil",
            "cn.hutool.core.util.JNDIUtil",
            "cn.hutool.core.util.ServiceLoaderUtil",
            "cn.hutool.core.util.XmlUtil",
            "cn.hutool.core.util.ModifierUtil",
            "org.htmlunit.corejs.javascript.Context",
            "org.htmlunit.corejs.javascript.ContextFactory",
            "org.htmlunit.corejs.javascript.SecurityController",
            "org.htmlunit.corejs.javascript.PolicySecurityController",
            "org.htmlunit.corejs.javascript.ScriptRuntime",
            "org.htmlunit.corejs.javascript.DefiningClassLoader",
            "org.htmlunit.corejs.javascript.ClassCache",
            "org.htmlunit.corejs.javascript.NativeJavaTopPackage",
            "org.htmlunit.corejs.javascript.optimizer",
            "org.htmlunit.corejs.classfile",
            "io.legado.app.data.AppDatabase",
            "io.legado.app.data.AppDatabase_Impl",
            "io.legado.app.data.AppDatabaseKt",
            "io.legado.app.utils.ContextExtensionsKt",
            "io.legado.app.utils.FileUtils",
            "io.legado.app.utils.FileDoc",
            "io.legado.app.utils.FileDocExtensionsKt",
            "io.legado.app.utils.DocumentUtils",
            "io.legado.app.utils.UriExtensionsKt",
            "io.legado.app.utils.PreferencesExtensionsKt",
            "io.legado.app.utils.AsyncFileHandler",
            "io.legado.app.utils.ArchiveUtils",
            "io.legado.app.utils.ACache",
            "io.legado.app.utils.compress",
            "io.legado.app.help.CacheManager",
            "io.legado.app.help.DirectLinkUpload",
            "io.legado.app.help.RuleBigDataHelp",
            "io.legado.app.help.book",
            "io.legado.app.help.config",
            "io.legado.app.help.source",
            "io.legado.app.help.http.HttpLogStore",
            "io.legado.app.help.http.HttpHelperKt",
            "io.legado.app.help.AppWebDav",
            "io.legado.app.lib.webdav",
            "io.legado.app.model.localBook",
            "java.util.logging.FileHandler",
            "android.webkit",
            "okhttp3",
            "org.jsoup.helper",
            "org.apache.commons.text.lookup",
            "cn.hutool.core.util.URLUtil",
            "cn.hutool.core.util.ZipUtil",
            "cn.hutool.core.util.SystemPropsUtil",
            "cn.hutool.core.thread",
            "cn.hutool.core.net",
            "cn.hutool.core.compiler",
            "kotlin.io",
            "kotlin.concurrent",
            "kotlinx.coroutines",
            "org.nanohttpd",
            "io.ktor",
            "me.zhanghai.android.libarchive",
            "androidx.core.content.FileProvider",
            "splitties.init.AppCtxKt",
            "okio.JvmSystemFileSystem",
            "okio.JvmFileHandle",
            "okio.NioSystemFileSystem",
            "okio.NioFileSystemFileHandle",
            "okio.Path",

            "android.system",
            "android.database",
            "androidx.sqlite.db",
            "androidx.room",
            "cn.hutool.core.io",
            "cn.hutool.core.bean",
            "cn.hutool.core.lang.reflect",
            "dalvik.system",
            "java.net.URLConnection",
            "javax.net",
            "java.util.concurrent.Executor",
            "java.util.concurrent.ExecutorService",
            "java.util.concurrent.ThreadPoolExecutor",
            "java.util.concurrent.ScheduledThreadPoolExecutor",
            "java.util.concurrent.ForkJoinPool",
            "java.util.concurrent.ForkJoinTask",
            "java.util.concurrent.CompletableFuture",
            "java.util.concurrent.ThreadFactory",
            "java.util.Timer",
            "java.nio.channels",
            "java.nio.file",
            "java.lang.reflect",
            "java.lang.invoke",
            "java.util.zip.ZipFile",
            "java.util.jar",
            "javax.xml",
            "io.legado.app.data.dao",
            "io.legado.app.help.storage",
            "io.legado.app.web",
            "io.legado.app.api.controller",
            "com.script",
            "org.mozilla",
            "sun",
            "libcore",
        ).let { ClassNameMatcher(it) }
    }

    private val systemClassProtectedName by lazy {
        Collections.unmodifiableSet(
            hashSetOf(
                "load",
                "loadLibrary",
                "exit",
                "getenv",
                "getProperty",
                "setProperty",
                "getProperties",
                "setProperties",
                "properties",
                "clearProperty",
                "inheritedChannel",
                "getSecurityManager",
                "setSecurityManager",
                "securityManager",
                "console",
                "setIn",
                "setOut",
                "setErr",
            )
        )
    }

    internal val urlBlockedMethods: Set<String> by lazy {
        Collections.unmodifiableSet(
            hashSetOf("openStream", "openConnection", "getContent", "content")
        )
    }

    private val protectedClasses by lazy {
        arrayOf(
            ClassLoader::class.java,
            Class::class.java,
            Member::class.java,
            Context::class.java,
            ObjectInputStream::class.java,
            ObjectOutputStream::class.java,
            Socket::class.java,
            ServerSocket::class.java,
            DatagramSocket::class.java,
            URLConnection::class.java,
            Process::class.java,
            Thread::class.java,
            Executor::class.java,
            okio.FileSystem::class.java,
            okio.FileHandle::class.java,
            okio.Path::class.java,
            android.content.Context::class.java,
        ) + if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            arrayOf(FileSystem::class.java, Path::class.java)
        } else {
            emptyArray()
        }
    }

    fun visibleToScripts(obj: Any): Boolean {
        when (obj) {
            is ClassLoader,
            is Class<*>,
            is Member,
            is Context,
            is ObjectInputStream,
            is ObjectOutputStream,
            is Socket,
            is ServerSocket,
            is DatagramSocket,
            is URLConnection,
            is Process,
            is Thread,
            is Executor,
            is okio.FileSystem,
            is okio.FileHandle,
            is okio.Path,
            is android.content.Context -> return false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            when (obj) {
                is FileSystem,
                is Path -> return false
            }
        }
        return visibleToScripts(obj.javaClass.name)
    }

    fun visibleToScripts(clazz: Class<*>): Boolean {
        protectedClasses.forEach {
            if (it.isAssignableFrom(clazz)) {
                return false
            }
        }
        return visibleToScripts(clazz.name)
    }

    private val jsoupProtectedNames by lazy {
        Collections.unmodifiableSet(hashSetOf("connect", "newSession"))
    }

    fun wrapJavaClass(scope: VarScope, javaClass: Class<*>): Scriptable {
        return when (javaClass.name) {
            System::class.java.name -> {
                ProtectedNativeJavaClass(scope, javaClass, systemClassProtectedName)
            }

            "org.jsoup.Jsoup" -> {
                GuardedJsoupJavaClass(scope, javaClass, jsoupProtectedNames)
            }

            else -> ProtectedNativeJavaClass(scope, javaClass)
        }
    }

    private class GuardedJsoupJavaClass(
        scope: VarScope,
        javaClass: Class<*>,
        protectedNames: Set<String>,
    ) : ProtectedNativeJavaClass(scope, javaClass, protectedNames) {

        override fun get(name: String, start: Scriptable?): Any? {
            if (name == "parse") {
                val member = super.get(name, start)
                if (member is org.htmlunit.corejs.javascript.Function) {
                    return object : org.htmlunit.corejs.javascript.BaseFunction() {
                        override fun call(
                            cx: org.htmlunit.corejs.javascript.Context,
                            callScope: VarScope,
                            thisObj: Scriptable?,
                            args: Array<out Any?>,
                        ): Any? {
                            val first = args.firstOrNull()?.let { arg ->
                                if (arg is org.htmlunit.corejs.javascript.Wrapper) arg.unwrap() else arg
                            }
                            if (first != null && first !is CharSequence) {
                                throw SecurityException("Blocked Jsoup.parse overload for ${first.javaClass.name}")
                            }
                            return member.call(cx, callScope, thisObj, args)
                        }
                    }
                }
                return member
            }
            return super.get(name, start)
        }
    }

    override fun visibleToScripts(fullClassName: String): Boolean {
        return !protectedClassNamesMatcher.match(fullClassName)
    }

}
