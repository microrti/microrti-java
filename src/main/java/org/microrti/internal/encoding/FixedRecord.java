package org.microrti.internal.encoding;

import hla.rti1516_2025.encoding.ByteWrapper;
import hla.rti1516_2025.encoding.DataElement;
import hla.rti1516_2025.encoding.DecoderException;
import hla.rti1516_2025.encoding.HLAfixedRecord;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;

/**
 * HLAfixedRecord (IEEE 1516.2-2025, 4.14.10.1): fields of any datatypes, encoded in the order they were
 * added, each at its octet boundary, and nothing after the last one. The octet boundary of the record is
 * the largest boundary of its fields, 1 for a record without fields.
 */
final class FixedRecord extends Element<HLAfixedRecord> implements HLAfixedRecord {
   private final List<DataElement> fields = new ArrayList<>();

   @Override
   public void add(DataElement dataElement) {
      fields.add(Objects.requireNonNull(dataElement, "an HLAfixedRecord has no null field"));
   }

   @Override
   public int size() {
      return fields.size();
   }

   @Override
   public DataElement get(int index) {
      return fields.get(index);
   }

   @Override
   public Iterator<DataElement> iterator() {
      return Collections.unmodifiableList(fields).iterator();
   }

   @Override
   public int getOctetBoundary() {
      int boundary = 1;
      for (DataElement field : fields) {
         boundary = Math.max(boundary, field.getOctetBoundary());
      }
      return boundary;
   }

   @Override
   long endFrom(long start) {
      long at = start;
      for (DataElement field : fields) {
         at = Wire.end(field, at);
      }
      return at;
   }

   @Override
   void write(ByteWrapper wrapper) {
      for (DataElement field : fields) {
         Wire.encode(field, wrapper);
      }
   }

   @Override
   void read(ByteWrapper wrapper) throws DecoderException {
      for (DataElement field : fields) {
         Wire.decode(field, wrapper);
      }
   }

   @Override
   public String toString() {
      return "HLAfixedRecord" + fields;
   }
}
