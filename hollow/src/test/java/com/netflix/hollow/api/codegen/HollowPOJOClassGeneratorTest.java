/*
 *  Copyright 2016-2019 Netflix, Inc.
 *
 *     Licensed under the Apache License, Version 2.0 (the "License");
 *     you may not use this file except in compliance with the License.
 *     You may obtain a copy of the License at
 *
 *         http://www.apache.org/licenses/LICENSE-2.0
 *
 *     Unless required by applicable law or agreed to in writing, software
 *     distributed under the License is distributed on an "AS IS" BASIS,
 *     WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *     See the License for the specific language governing permissions and
 *     limitations under the License.
 */
package com.netflix.hollow.api.codegen;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import com.netflix.hollow.core.write.HollowWriteStateEngine;
import com.netflix.hollow.core.write.objectmapper.HollowInline;
import com.netflix.hollow.core.write.objectmapper.HollowObjectMapper;
import java.io.File;
import java.lang.reflect.Field;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import org.junit.Test;

public class HollowPOJOClassGeneratorTest {

    @SuppressWarnings("unused")
    private static class DoubleFieldsModel {
        double first;
        double second;
        double temp;
    }

    @SuppressWarnings("unused")
    private static class BytesAndStringModel {
        byte[] payload;
        @HollowInline String label;
    }

    private Class<?> generateAndLoad(Class<?> modelClass, String pkg, String suffix) throws Exception {
        HollowWriteStateEngine stateEngine = new HollowWriteStateEngine();
        HollowObjectMapper mapper = new HollowObjectMapper(stateEngine);
        mapper.initializeTypeState(modelClass);

        File tmpRoot = Files.createTempDirectory("hollow-pojo-test").toFile();
        File srcDir = new File(tmpRoot, "src");
        File classesDir = new File(tmpRoot, "classes");
        srcDir.mkdirs();
        classesDir.mkdirs();

        try {
            HollowPOJOGenerator generator = new HollowPOJOGenerator(pkg, suffix, stateEngine);
            generator.generateFiles(srcDir);
            HollowCodeGenerationCompileUtil.compileSrcFiles(srcDir.getAbsolutePath(), classesDir.getAbsolutePath());

            URLClassLoader loader = new URLClassLoader(
                    new URL[]{classesDir.toURI().toURL()},
                    getClass().getClassLoader());
            return loader.loadClass(pkg + "." + modelClass.getSimpleName() + suffix);
        } finally {
            HollowCodeGenerationCompileUtil.cleanupFolder(tmpRoot, null);
        }
    }

    @Test
    public void doubleFieldsGenerateCompilableCode() throws Exception {
        Class<?> pojoClass = generateAndLoad(DoubleFieldsModel.class, "com.netflix.hollow.test.pojo.doubles", "POJO");

        Object a = pojoClass.getDeclaredConstructor().newInstance();
        Object b = pojoClass.getDeclaredConstructor().newInstance();
        Object c = pojoClass.getDeclaredConstructor().newInstance();

        Field first = pojoClass.getField("first");
        Field second = pojoClass.getField("second");
        Field temp = pojoClass.getField("temp");

        first.setDouble(a, 1.5);
        second.setDouble(a, -2.25);
        temp.setDouble(a, 3.75);

        first.setDouble(b, 1.5);
        second.setDouble(b, -2.25);
        temp.setDouble(b, 3.75);

        first.setDouble(c, 1.5);
        second.setDouble(c, 9.5);
        temp.setDouble(c, 3.75);

        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, c);
    }

    @Test
    public void bytesFieldsUseContentEqualityAndHashCode() throws Exception {
        Class<?> pojoClass = generateAndLoad(BytesAndStringModel.class, "com.netflix.hollow.test.pojo.bytes", "POJO");

        Object a = pojoClass.getDeclaredConstructor().newInstance();
        Object b = pojoClass.getDeclaredConstructor().newInstance();
        Object c = pojoClass.getDeclaredConstructor().newInstance();
        Object nullA = pojoClass.getDeclaredConstructor().newInstance();
        Object nullB = pojoClass.getDeclaredConstructor().newInstance();

        Field payload = pojoClass.getField("payload");
        Field label = pojoClass.getField("label");

        payload.set(a, new byte[]{1, 2, 3, 4});
        label.set(a, new String("same"));

        payload.set(b, new byte[]{1, 2, 3, 4});
        label.set(b, new String("same"));

        payload.set(c, new byte[]{1, 2, 3, 5});
        label.set(c, new String("same"));

        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, c);

        assertEquals(nullA, nullB);
        assertEquals(nullA.hashCode(), nullB.hashCode());
        assertNotEquals(a, nullA);
    }
}
