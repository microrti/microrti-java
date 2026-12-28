package org.microrti.internal.encoding;

import hla.rti1516_2025.encoding.ByteWrapper;
import hla.rti1516_2025.encoding.DataElement;
import hla.rti1516_2025.encoding.DecoderException;
import hla.rti1516_2025.encoding.EncoderException;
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
 *
 * <p>A field whose octet boundary is not known ({@link Layout}) can only be the first, which starts where the
 * record does.
 */
final class FixedRecord extends Constructed<HLAfixedRecord> implements HLAfixedRecord {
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
   Layout describe() {
      return Layout.record(fields);
   }

   @Override
   int settledBoundary() {
      int boundary = 1;
      for (DataElement field : fields) {
         int next = Layout.settledBoundary(field);
         if (next == 0) {
            return 0;
         }
         boundary = Math.max(boundary, next);
      }
      return boundary;
   }

   @Override
   boolean covered(Layout layout) {
      return layout.coversRecord(fields);
   }

   /** Why a field has no place behind the ones before it, {@code null} if it has. */
   private static String misplaced(int index, Layout field) {
      return index == 0 || field.problem() == null ? null
         : "field " + index + " of an HLAfixedRecord cannot be placed: " + field.problem();
   }

   @Override
   long endFrom(long start, Layout layout) {
      long at = start;
      for (int index = 0; index < fields.size(); index++) {
         DataElement member = fields.get(index);
         Layout field = layout.field(index, member);
         // First what is wrong with the field itself, if anything is.
         at = Wire.end(member, at, field);
         String misplaced = misplaced(index, field);
         if (misplaced != null) {
            throw new EncoderException(misplaced);
         }
      }
      return at;
   }

   @Override
   void write(ByteWrapper wrapper, Layout layout) {
      for (int index = 0; index < fields.size(); index++) {
         DataElement member = fields.get(index);
         Wire.encode(member, wrapper, layout.field(index, member));
      }
   }

   @Override
   void read(ByteWrapper wrapper, Layout layout) throws DecoderException {
      for (int index = 0; index < fields.size(); index++) {
         DataElement member = fields.get(index);
         Layout field = layout.field(index, member);
         String misplaced = misplaced(index, field);
         if (misplaced != null) {
            throw new DecoderException(misplaced);
         }
         Wire.decode(member, wrapper, field);
      }
   }

   @Override
   public String toString() {
      return "HLAfixedRecord" + fields;
   }
}
