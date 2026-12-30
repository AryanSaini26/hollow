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
 *
 */
package com.netflix.hollow.tools.history;

import com.netflix.hollow.core.AbstractStateEngineTest;
import com.netflix.hollow.core.index.key.PrimaryKey;
import com.netflix.hollow.core.read.engine.HollowReadStateEngine;
import com.netflix.hollow.core.read.engine.object.HollowObjectTypeReadState;
import com.netflix.hollow.core.schema.HollowObjectSchema;
import com.netflix.hollow.core.schema.HollowObjectSchema.FieldType;
import com.netflix.hollow.core.util.IntList;
import com.netflix.hollow.core.util.StateEngineRoundTripper;
import com.netflix.hollow.core.write.HollowObjectTypeWriteState;
import com.netflix.hollow.core.write.HollowObjectWriteRecord;
import com.netflix.hollow.core.write.HollowWriteStateEngine;
import com.netflix.hollow.tools.history.keyindex.HollowHistoryKeyIndex;
import java.io.IOException;
import java.util.Arrays;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

public class HollowHistoryKeyIndexTest extends AbstractStateEngineTest {

    private HollowObjectSchema aSchema;
    private HollowObjectSchema bSchema;

    @Before
    public void setUp() {
        aSchema = new HollowObjectSchema("A", 3);
        aSchema.addField("id", FieldType.FLOAT);
        aSchema.addField("anotherField", FieldType.LONG);
        aSchema.addField("bRef", FieldType.REFERENCE, "B");

        bSchema = new HollowObjectSchema("B", 2, new PrimaryKey("B", "id"));
        bSchema.addField("id", FieldType.STRING);
        bSchema.addField("anotherField", FieldType.DOUBLE);

        super.setUp();
    }

    @Test
    public void extractsAndIndexesKeyRecords() throws IOException {
        HollowReadStateEngine readEngine = newReadStateEngine();
        StateEngineRoundTripper.roundTripSnapshot(writeStateEngine, readEngine);
        HollowHistory history = new HollowHistory(readEngine, 1L, 1);
        HollowHistoryKeyIndex keyIdx = new HollowHistoryKeyIndex(history);
        keyIdx.addTypeIndex("A", "id", "bRef.id");
        keyIdx.addTypeIndex("B", "id");

        keyIdx.indexTypeField("A", "bRef");
        keyIdx.indexTypeField("A", "id");
        keyIdx.indexTypeField("B", "id");

        addRecord(1.1F, "one", 1L, 1.1D);
        addRecord(2.2F, "two", 2L, 2.2D);
        addRecord(3.3F, "one", 3L, 1.1D);

        roundTripSnapshot();

        assertResults(keyIdx, "A", "two");

        keyIdx.update(readStateEngine, false);

        addRecord(1.1F, "one", 1L, 1.1D);
        //addRecord(2.2F, "2.2", 2L, 2.2D);
        addRecord(3.3F, "one", 3L, 1.1D);
        addRecord(4.4F, "four", 4L, 4.4D);

        roundTripDelta();
        keyIdx.update(readStateEngine, true);

        addRecord(1.1F, "one", 1L, 1.1D);
        addRecord(5.5F, "five!", 5L, 5.5D);
        addRecord(3.3F, "one", 3L, 1.1D);
        addRecord(4.4F, "four", 4L, 4.4D);

        roundTripDelta();
        keyIdx.update(readStateEngine, true);

        HollowObjectTypeReadState typeState = (HollowObjectTypeReadState) readStateEngine.getTypeState("A");

        Assert.assertEquals(0, keyIdx.getRecordKeyOrdinal(typeState, 0));
        Assert.assertEquals("1.1:one", keyIdx.getKeyDisplayString("A", 0));

        Assert.assertEquals(4, keyIdx.getRecordKeyOrdinal(typeState, 1));
        Assert.assertEquals("5.5:five!", keyIdx.getKeyDisplayString("A", 4));

        Assert.assertEquals(2, keyIdx.getRecordKeyOrdinal(typeState, 2));
        Assert.assertEquals("3.3:one", keyIdx.getKeyDisplayString("A", 2));

        Assert.assertEquals(3, keyIdx.getRecordKeyOrdinal(typeState, 3));
        Assert.assertEquals("4.4:four", keyIdx.getKeyDisplayString("A", 3));

        Assert.assertEquals("2.2:two", keyIdx.getKeyDisplayString("A", 1));

        /// query returns all matching keys
        assertResults(keyIdx, "A", "1.1:one", 0);
        assertResults(keyIdx, "A", "3.3:one", 2);
        assertResults(keyIdx, "A", "4.4:four", 3);
        assertResults(keyIdx, "A", "5.5:five!", 4);
        assertResults(keyIdx, "A", "5.5!:five!" );
        assertResults(keyIdx, "A", "5.5:five!:" );
        assertResults(keyIdx, "A", "5.5:");

        assertResults(keyIdx, "A", "one", 0, 2);
        assertResults(keyIdx, "A", "two", 1);
        assertResults(keyIdx, "A", "four", 3);
        assertResults(keyIdx, "A", "five!", 4);

        assertResults(keyIdx, "A", "1.1", 0);
        assertResults(keyIdx, "A", "2.2", 1);
        assertResults(keyIdx, "A", "3.3", 2);
        assertResults(keyIdx, "A", "4.4", 3);
        assertResults(keyIdx, "A", "5.5", 4);

        assertResults(keyIdx, "A", "notfound");

        assertResults(keyIdx, "B", "one", 0);
        assertResults(keyIdx, "B", "two", 1);
        assertResults(keyIdx, "B", "four", 2);
        assertResults(keyIdx, "B", "five!", 3);
    }

    @Test
    public void escapedColonInKeyIsUnescapedBeforeLookup() throws IOException {
        // B has a single-field STRING primary key; A has a composite float:string key.
        // When a key value contains ':', the UI requires the user to type '\:'.
        // The escaped form must be unescaped before hash-index lookup, otherwise the
        // hash of "Video\:1234" != hash of stored "Video:1234" and no match is found.
        HollowReadStateEngine readEngine = newReadStateEngine();
        StateEngineRoundTripper.roundTripSnapshot(writeStateEngine, readEngine);
        HollowHistory history = new HollowHistory(readEngine, 1L, 1);
        HollowHistoryKeyIndex keyIdx = new HollowHistoryKeyIndex(history);
        keyIdx.addTypeIndex("A", "id", "bRef.id");
        keyIdx.addTypeIndex("B", "id");
        keyIdx.indexTypeField("A", "bRef");
        keyIdx.indexTypeField("A", "id");
        keyIdx.indexTypeField("B", "id");

        addRecord(1.0F, "Video:1234", 1L, 1.0D);
        addRecord(2.0F, "A:B:C", 2L, 2.0D);

        roundTripSnapshot();
        keyIdx.update(readStateEngine, false);

        // Non-composite path (single-field STRING PK): escaped colon is unescaped before hash lookup
        assertResults(keyIdx, "B", "Video\\:1234", 0);
        assertResults(keyIdx, "B", "A\\:B\\:C", 1);

        // Composite path (float:string PK): escaped colon in the string component is unescaped
        assertResults(keyIdx, "A", "1.0:Video\\:1234", 0);
        assertResults(keyIdx, "A", "2.0:A\\:B\\:C", 1);

        // Non-existent key returns no results
        assertResults(keyIdx, "B", "notfound");
        assertResults(keyIdx, "A", "9.9:notfound");
    }

    @Test
    public void nullPrimaryKeyFieldThrowsWithTypeAndFieldContext() throws IOException {
        HollowObjectWriteRecord bRec = new HollowObjectWriteRecord(bSchema);
        bRec.setString("id", null);
        bRec.setDouble("anotherField", 1.1D);
        writeStateEngine.add("B", bRec);

        roundTripSnapshot();
        HollowHistory history = new HollowHistory(readStateEngine, 1L, 1);
        HollowHistoryKeyIndex keyIdx = new HollowHistoryKeyIndex(history);
        keyIdx.addTypeIndex("B", "id");
        keyIdx.indexTypeField("B", "id");

        try {
            keyIdx.update(readStateEngine, false);
            Assert.fail("Expected IllegalArgumentException for null primary key field");
        } catch (RuntimeException e) {
            Throwable root = e;
            while (root.getCause() != null && !(root instanceof IllegalArgumentException)) {
                root = root.getCause();
            }
            Assert.assertTrue("Expected IllegalArgumentException, got " + root,
                    root instanceof IllegalArgumentException);
            String msg = root.getMessage();
            Assert.assertNotNull(msg);
            Assert.assertTrue("Message should include type, was: " + msg, msg.contains("type='B'"));
            Assert.assertTrue("Message should include fieldPath, was: " + msg, msg.contains("fieldPath='id'"));
            Assert.assertTrue("Message should include recordOrdinal, was: " + msg, msg.contains("recordOrdinal="));
        }
    }

    @Test
    public void bytesPrimaryKeySupportsDeltaDoubleSnapshotAndLookup() throws IOException {
        HollowObjectSchema bytesSchema = new HollowObjectSchema("BytesRec", 3, new PrimaryKey("BytesRec", "id"));
        bytesSchema.addField("id", FieldType.BYTES);
        bytesSchema.addField("tag", FieldType.STRING);
        bytesSchema.addField("val", FieldType.INT);

        HollowObjectSchema compositeSchema = new HollowObjectSchema("BytesComposite", 3, new PrimaryKey("BytesComposite", "id", "tag"));
        compositeSchema.addField("id", FieldType.BYTES);
        compositeSchema.addField("tag", FieldType.STRING);
        compositeSchema.addField("val", FieldType.INT);

        com.netflix.hollow.core.write.HollowWriteStateEngine writeEngine = new com.netflix.hollow.core.write.HollowWriteStateEngine();
        writeEngine.addTypeState(new HollowObjectTypeWriteState(bytesSchema));
        writeEngine.addTypeState(new HollowObjectTypeWriteState(compositeSchema));

        byte[] emptyKey = new byte[0];
        byte[] shortKey = new byte[]{1, 2, -3, 127};
        byte[] longKey = new byte[160];
        for (int i = 0; i < longKey.length; i++) {
            longKey[i] = (byte) (i * 3 - 64);
        }

        // State 1 (initial snapshot)
        addBytesRec(writeEngine, bytesSchema, emptyKey, "e", 1);
        addBytesRec(writeEngine, bytesSchema, shortKey, "s", 10);
        addBytesRec(writeEngine, bytesSchema, longKey, "l", 100);
        addBytesRec(writeEngine, compositeSchema, shortKey, "alpha", 10);

        HollowReadStateEngine readEngine = new HollowReadStateEngine();
        StateEngineRoundTripper.roundTripSnapshot(writeEngine, readEngine);

        HollowHistory history = new HollowHistory(readEngine, 1L, 10);
        history.getKeyIndex().addTypeIndex("BytesRec", "id");
        history.getKeyIndex().indexTypeField("BytesRec", "id");
        history.getKeyIndex().addTypeIndex("BytesComposite", "id", "tag");
        history.getKeyIndex().indexTypeField("BytesComposite", "id");
        history.getKeyIndex().indexTypeField("BytesComposite", "tag");
        history.getKeyIndex().update(readEngine, false);

        // State 2 (delta: modify shortKey, add newKey)
        byte[] addedKey = new byte[]{9, 8, 7};
        writeEngine.prepareForNextCycle();
        addBytesRec(writeEngine, bytesSchema, emptyKey.clone(), "e", 1);
        addBytesRec(writeEngine, bytesSchema, shortKey.clone(), "s", 20);
        addBytesRec(writeEngine, bytesSchema, longKey.clone(), "l", 100);
        addBytesRec(writeEngine, bytesSchema, addedKey, "a", 30);
        addBytesRec(writeEngine, compositeSchema, shortKey.clone(), "alpha", 20);

        StateEngineRoundTripper.roundTripDelta(writeEngine, readEngine);
        history.deltaOccurred(2L);

        HollowHistoryKeyIndex keyIdx = history.getKeyIndex();
        Assert.assertEquals(4, keyIdx.getTypeKeyIndexes().get("BytesRec").getMaxIndexedOrdinal());
        Assert.assertEquals(1, keyIdx.getTypeKeyIndexes().get("BytesComposite").getMaxIndexedOrdinal());

        // Verify display strings and key lookup round-trip
        String shortDisplay = Arrays.toString(shortKey);
        String longDisplay = Arrays.toString(longKey);
        Assert.assertEquals("[]", keyIdx.getKeyDisplayString("BytesRec", 0));
        Assert.assertEquals(shortDisplay, keyIdx.getKeyDisplayString("BytesRec", 1));
        Assert.assertEquals(longDisplay, keyIdx.getKeyDisplayString("BytesRec", 2));
        Assert.assertEquals(shortDisplay + ":alpha", keyIdx.getKeyDisplayString("BytesComposite", 0));

        assertResults(keyIdx, "BytesRec", "[]", 0);
        assertResults(keyIdx, "BytesRec", shortDisplay, 1);
        assertResults(keyIdx, "BytesRec", longDisplay, 2);
        assertResults(keyIdx, "BytesRec", Arrays.toString(addedKey), 3);
        assertResults(keyIdx, "BytesRec", "[99, 98]");
        assertResults(keyIdx, "BytesRec", "not-bytes");
        assertResults(keyIdx, "BytesComposite", shortDisplay + ":alpha", 0);

        // State 3 (double snapshot: same keys in fresh byte[] instances, plus one new key)
        byte[] dsNewKey = new byte[]{42, 43};
        HollowWriteStateEngine writeEngine2 = new HollowWriteStateEngine();
        writeEngine2.addTypeState(new HollowObjectTypeWriteState(bytesSchema));
        writeEngine2.addTypeState(new HollowObjectTypeWriteState(compositeSchema));
        addBytesRec(writeEngine2, bytesSchema, emptyKey.clone(), "e", 1);
        addBytesRec(writeEngine2, bytesSchema, shortKey.clone(), "s", 30);
        addBytesRec(writeEngine2, bytesSchema, longKey.clone(), "l", 200);
        addBytesRec(writeEngine2, bytesSchema, addedKey.clone(), "a", 30);
        addBytesRec(writeEngine2, bytesSchema, dsNewKey, "d", 40);
        addBytesRec(writeEngine2, compositeSchema, shortKey.clone(), "alpha", 30);

        HollowReadStateEngine readEngine2 = new HollowReadStateEngine();
        StateEngineRoundTripper.roundTripSnapshot(writeEngine2, readEngine2);
        history.doubleSnapshotOccurred(readEngine2, 3L);

        // All previously indexed BYTES primary keys resolve to their original key ordinals by content
        HollowObjectTypeReadState bytesTypeState2 = (HollowObjectTypeReadState) readEngine2.getTypeState("BytesRec");
        Assert.assertEquals(0, keyIdx.getRecordKeyOrdinal(bytesTypeState2, 0));
        Assert.assertEquals(1, keyIdx.getRecordKeyOrdinal(bytesTypeState2, 1));
        Assert.assertEquals(2, keyIdx.getRecordKeyOrdinal(bytesTypeState2, 2));
        Assert.assertEquals(3, keyIdx.getRecordKeyOrdinal(bytesTypeState2, 3));
        HollowObjectTypeReadState compTypeState2 = (HollowObjectTypeReadState) readEngine2.getTypeState("BytesComposite");
        Assert.assertEquals(0, keyIdx.getRecordKeyOrdinal(compTypeState2, 0));
    }

    private static void addBytesRec(
            com.netflix.hollow.core.write.HollowWriteStateEngine writeEngine,
            HollowObjectSchema schema, byte[] id, String tag, int val) {
        HollowObjectWriteRecord rec = new HollowObjectWriteRecord(schema);
        rec.setBytes("id", id);
        rec.setString("tag", tag);
        rec.setInt("val", val);
        writeEngine.add(schema.getName(), rec);
    }

    private void assertResults(HollowHistoryKeyIndex keyIdx, String type, String query, int... expectedResults) {
        IntList actualResults = keyIdx.getTypeKeyIndexes().get(type).queryIndexedFields(query);

        Assert.assertEquals(expectedResults.length, actualResults.size());

        actualResults.sort();
        for(int i=0;i<expectedResults.length;i++) {
            Assert.assertEquals(expectedResults[i], actualResults.get(i));
        }
    }

    private void addRecord(float aId, String bId, long anotherAField, double anotherBField) {
        HollowObjectWriteRecord bRec = new HollowObjectWriteRecord(bSchema);
        bRec.setString("id", bId);
        bRec.setDouble("anotherField", anotherBField);
        int bOrdinal = writeStateEngine.add("B", bRec);

        HollowObjectWriteRecord aRec = new HollowObjectWriteRecord(aSchema);
        aRec.setFloat("id", aId);
        aRec.setReference("bRef", bOrdinal);
        aRec.setLong("anotherField", anotherAField);
        writeStateEngine.add("A", aRec);
    }

    @Override
    protected void initializeTypeStates() {
        HollowObjectTypeWriteState aWriteState = new HollowObjectTypeWriteState(aSchema);
        HollowObjectTypeWriteState bWriteState = new HollowObjectTypeWriteState(bSchema);
        writeStateEngine.addTypeState(aWriteState);
        writeStateEngine.addTypeState(bWriteState);
    }

}
