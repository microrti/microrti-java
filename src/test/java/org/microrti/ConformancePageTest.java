package org.microrti;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.platform.commons.annotation.Testable;

/**
 * {@code docs/CONFORMANCE.md} stays true: every test it cites is a test method of the class of the file it
 * links to, every row of its tables of choices, of exceptions and of deviations cites one, and its other
 * links lead somewhere.
 */
class ConformancePageTest {
   private static final Path PROJECT = Paths.get(System.getProperty("microrti.project.directory", "."));
   private static final Path DOCS = PROJECT.resolve("docs");
   private static final Path TESTS = PROJECT.resolve("src").resolve("test").resolve("java");

   /** The sections whose table rows must each cite a test. */
   private static final List<String> PROVED = Arrays.asList("Choices where the standard leaves room",
      "Exceptions that cannot occur", "Known deviations");

   /** A Markdown link of the page: its text and its target, with the line it is on. */
   static final class Link {
      final String text;
      final String target;
      final int line;

      Link(String text, String target, int line) {
         this.text = text;
         this.target = target;
         this.line = line;
      }
   }

   private static List<String> page() throws IOException {
      return Files.readAllLines(DOCS.resolve("CONFORMANCE.md"), StandardCharsets.UTF_8);
   }

   /**
    * The inline links {@code [text](target)} of these lines, in order. A link is found from its {@code ](},
    * and its text starts after the last {@code [} before it: a bracket in the prose before a link is not
    * taken for the start of the link.
    */
   static List<Link> links(List<String> lines) {
      List<Link> found = new ArrayList<>();
      for (int index = 0; index < lines.size(); index++) {
         String rest = lines.get(index);
         int middle;
         while ((middle = rest.indexOf("](")) >= 0) {
            String targetAndMore = rest.substring(middle + 2);
            int end = targetAndMore.indexOf(')');
            if (end < 0) {
               break;
            }
            int open = rest.lastIndexOf('[', middle);
            if (open >= 0) {
               found.add(new Link(rest.substring(open + 1, middle), targetAndMore.substring(0, end), index + 1));
            }
            rest = targetAndMore.substring(end + 1);
         }
      }
      return found;
   }

   /** The method name a link cites as a test: a name in backticks that links to a Java file; else null. */
   static String citedTest(Link link) {
      String text = link.text;
      if (text.length() < 3 || !text.startsWith("`") || !text.endsWith("`") || !link.target.endsWith(".java")) {
         return null;
      }
      String name = text.substring(1, text.length() - 1);
      if (!Character.isJavaIdentifierStart(name.charAt(0)) || !Character.isLowerCase(name.charAt(0))) {
         return null;
      }
      for (char c : name.toCharArray()) {
         if (!Character.isJavaIdentifierPart(c)) {
            return null;
         }
      }
      return name;
   }

   /**
    * Why {@code name} is not a test method of {@code type} that runs: null when it is one. A test method is
    * one that JUnit can run (an annotation that is, or is annotated with, {@link Testable}: {@code @Test},
    * {@code @ParameterizedTest} and the others), and a disabled one proves nothing.
    */
   static String whyNotATest(Class<?> type, String name) {
      boolean found = false;
      for (Method method : type.getDeclaredMethods()) {
         if (!method.getName().equals(name)) {
            continue;
         }
         found = true;
         if (method.isAnnotationPresent(Disabled.class)) {
            return "is disabled";
         }
         for (Annotation annotation : method.getAnnotations()) {
            if (testable(annotation.annotationType(), new HashSet<>())) {
               return null;
            }
         }
      }
      return found ? "is not a test method" : "does not exist";
   }

   /** Whether an annotation is {@link Testable} or carries it, at any depth ({@code @ParameterizedTest} at two). */
   private static boolean testable(Class<? extends Annotation> kind, Set<Class<?>> seen) {
      if (kind == Testable.class) {
         return true;
      }
      if (!seen.add(kind)) {
         return false;
      }
      for (Annotation meta : kind.getAnnotations()) {
         if (testable(meta.annotationType(), seen)) {
            return true;
         }
      }
      return false;
   }

   /** The class a test file under {@code src/test/java} declares, from the target of a link of the page. */
   private static Class<?> testClass(String target) throws ClassNotFoundException {
      Path file = DOCS.resolve(target).normalize();
      Path relative = TESTS.normalize().relativize(file);
      if (relative.startsWith("..")) {
         throw new ClassNotFoundException(target + " is not under src/test/java");
      }
      String name = relative.toString().replace(relative.getFileSystem().getSeparator(), ".");
      name = name.substring(0, name.length() - ".java".length());
      return Class.forName(name, false, ConformancePageTest.class.getClassLoader());
   }

   /** The anchors GitHub gives the headings of the page. */
   static Set<String> anchors(List<String> lines) {
      Set<String> anchors = new TreeSet<>();
      for (String line : lines) {
         if (!line.startsWith("#")) {
            continue;
         }
         String heading = line.replaceFirst("^#+", "").trim().toLowerCase(Locale.ROOT);
         StringBuilder anchor = new StringBuilder();
         for (char c : heading.toCharArray()) {
            if (c == ' ') {
               anchor.append('-');
            } else if (Character.isLetterOrDigit(c) || c == '-' || c == '_') {
               anchor.append(c);
            }
         }
         anchors.add(anchor.toString());
      }
      return anchors;
   }

   @Test
   void everyTestThePageCitesExists() throws Exception {
      int cited = 0;
      List<String> problems = new ArrayList<>();
      for (Link link : links(page())) {
         String name = citedTest(link);
         if (name == null) {
            continue;
         }
         cited++;
         if (!Files.isRegularFile(DOCS.resolve(link.target))) {
            problems.add("line " + link.line + ": no file " + link.target);
            continue;
         }
         try {
            String why = whyNotATest(testClass(link.target), name);
            if (why != null) {
               problems.add("line " + link.line + ": " + name + " of " + link.target + " " + why);
            }
         } catch (ClassNotFoundException e) {
            problems.add("line " + link.line + ": " + link.target + ": " + e.getMessage());
         }
      }
      assertEquals(Arrays.asList(), problems, "docs/CONFORMANCE.md cites tests that do not run");
      assertTrue(cited > 100, "only " + cited + " tests cited: has the form of the links changed?");
   }

   @Test
   void everyRowOfTheTablesOfChoicesExceptionsAndDeviationsCitesATest() throws Exception {
      List<String> lines = page();
      String section = "";
      int rows = 0;
      List<String> problems = new ArrayList<>();
      for (int index = 0; index < lines.size(); index++) {
         String line = lines.get(index);
         if (line.startsWith("## ")) {
            section = line.substring(3).trim();
         }
         boolean header = index + 1 < lines.size() && lines.get(index + 1).startsWith("| ---");
         if (!PROVED.contains(section) || !line.startsWith("|") || line.startsWith("| ---") || header) {
            continue;
         }
         rows++;
         if (links(Arrays.asList(line)).stream().noneMatch(link -> citedTest(link) != null)) {
            problems.add("line " + (index + 1) + " (" + section + ") cites no test: " + line);
         }
      }
      assertEquals(Arrays.asList(), problems);
      assertTrue(rows > 50, "only " + rows + " rows found: have the sections been renamed?");
   }

   @Test
   void theOtherLinksOfThePageLeadSomewhere() throws Exception {
      List<String> lines = page();
      Set<String> anchors = anchors(lines);
      List<String> problems = new ArrayList<>();
      for (Link link : links(lines)) {
         if (link.target.startsWith("http://") || link.target.startsWith("https://")) {
            continue;
         }
         boolean found = link.target.startsWith("#")
            ? anchors.contains(link.target.substring(1))
            : Files.exists(DOCS.resolve(link.target));
         if (!found) {
            problems.add("line " + link.line + ": " + link.target);
         }
      }
      assertEquals(Arrays.asList(), problems, "links of docs/CONFORMANCE.md that lead nowhere");
   }

   @Test
   void theReadmeLinksToThePage() throws Exception {
      String readme = new String(Files.readAllBytes(PROJECT.resolve("README.md")), StandardCharsets.UTF_8);
      assertTrue(readme.contains("(docs/CONFORMANCE.md)"), "README.md does not link to the conformance page");
   }

   /** Methods for {@link #aTestIsRecognizedByItsAnnotation}; abstract, so that JUnit never runs them. */
   abstract static class Samples {
      @Test
      void plain() {
      }

      @ParameterizedTest
      @ValueSource(ints = 1)
      void parameterized(int value) {
      }

      @Disabled("a sample")
      @Test
      void disabled() {
      }

      void helper() {
      }
   }

   @Test
   void aTestIsRecognizedByItsAnnotation() {
      assertNull(whyNotATest(Samples.class, "plain"));
      assertNull(whyNotATest(Samples.class, "parameterized"));
      assertEquals("is disabled", whyNotATest(Samples.class, "disabled"));
      assertEquals("is not a test method", whyNotATest(Samples.class, "helper"));
      assertEquals("does not exist", whyNotATest(Samples.class, "plai"));

      List<Link> found = links(Arrays.asList(
         "| `[n)` | [`plain`](../src/test/java/A.java), [`A.java`](../src/test/java/A.java) | [doc](../README.md) |"));
      assertEquals(Arrays.asList("plain", null, null),
         Arrays.asList(citedTest(found.get(0)), citedTest(found.get(1)), citedTest(found.get(2))));
      assertEquals("`plain`", found.get(0).text);
      assertFalse(anchors(Arrays.asList("## Known deviations")).isEmpty());
      assertTrue(anchors(Arrays.asList("## Known deviations", "### Logical times (12.3, 12.4)"))
         .containsAll(Arrays.asList("known-deviations", "logical-times-123-124")));
   }
}
