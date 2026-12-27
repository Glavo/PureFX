/*
 * Copyright (c) 2009, 2014, Oracle and/or its affiliates. All rights reserved.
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

import com.sun.scenario.effect.compiler.JSLC;
import com.sun.scenario.effect.compiler.JSLC.JSLCInfo;
import java.io.File;

/**
 * This class is only used at build time to generate EffectPeer
 * implementations from the LinearConvolve JSL file, and should
 * not be included in the resulting runtime jar file.
 */
public class CompileLinearConvolve {
    static final int MAX_COMPILED_KERNEL_SIZE = 128;

    private static void compileLinearConvolve(JSLCInfo jslcinfo, String name)
        throws Exception
    {
        int outTypes = jslcinfo.outTypes;
        jslcinfo.shaderName = "Effect";
        File baseFile = jslcinfo.getJSLFile(name);
        String base = CompileJSL.readFile(baseFile);
        long basetime = baseFile.lastModified();

        jslcinfo.outTypes = (outTypes & (JSLC.OUT_HW_PEERS | JSLC.OUT_HW_SHADERS));
        jslcinfo.peerName = name;
        jslcinfo.genericsName = "LinearConvolveRenderState";
        jslcinfo.interfaceName = null; // "LinearConvolvePeer";
        int peersize = MAX_COMPILED_KERNEL_SIZE / 4;
        String genericbase = String.format(base, peersize, peersize);
        JSLC.compile(jslcinfo, genericbase, basetime);
    }

    public static void main(String[] args) throws Exception {
        JSLCInfo jslcinfo = new JSLCInfo("LinearConvolve[Shadow]");
        int index = jslcinfo.parseArgs(args);
        if (index != args.length - 1) {
            jslcinfo.usage(System.err);
        }
        String arg = args[index];
        if (arg.equals("LinearConvolve") ||
            arg.equals("LinearConvolveShadow"))
        {
            compileLinearConvolve(jslcinfo, arg);
        } else {
            jslcinfo.error("Unrecognized argument: "+arg);
        }
    }
}
