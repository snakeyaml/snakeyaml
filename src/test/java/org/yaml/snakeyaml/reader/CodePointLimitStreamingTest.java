/**
 * Copyright (c) 2008, SnakeYAML
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except
 * in compliance with the License. You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the License
 * is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express
 * or implied. See the License for the specific language governing permissions and limitations under
 * the License.
 */
package org.yaml.snakeyaml.reader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.Reader;
import java.io.StringReader;
import java.util.Arrays;
import java.util.Iterator;
import org.junit.Test;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.parser.Parser;
import org.yaml.snakeyaml.parser.ParserImpl;

/**
 * The codePointLimit must be enforced while reading, not only between tokens. Otherwise a single
 * huge token (quoted or plain scalar, comment) is fully buffered before the limit is checked.
 */
public class CodePointLimitStreamingTest {

  private static final int LIMIT = 100;
  // limit + reader slack + a few read buffers
  private static final long READ_BOUND = LIMIT + 1024 + 3 * 1024;

  /**
   * Streams prefix, then fillCount copies of fill, then suffix, without building it in memory.
   */
  static class CountingReader extends Reader {

    private final String prefix;
    private final char fill;
    private final String suffix;
    private final long total;
    private long position = 0;

    CountingReader(String prefix, char fill, long fillCount, String suffix) {
      this.prefix = prefix;
      this.fill = fill;
      this.suffix = suffix;
      this.total = prefix.length() + fillCount + suffix.length();
    }

    long charsRead() {
      return position;
    }

    @Override
    public int read(char[] buf, int off, int len) {
      if (position >= total) {
        return -1;
      }
      int n = 0;
      long fillEnd = total - suffix.length();
      while (n < len && position < total) {
        if (position < prefix.length()) {
          buf[off + n++] = prefix.charAt((int) position++);
        } else if (position < fillEnd) {
          int chunk = (int) Math.min(len - n, fillEnd - position);
          Arrays.fill(buf, off + n, off + n + chunk, fill);
          n += chunk;
          position += chunk;
        } else {
          buf[off + n++] = suffix.charAt((int) (position++ - fillEnd));
        }
      }
      return n;
    }

    @Override
    public void close() {}
  }

  static String repeat(char c, int count) {
    char[] chars = new char[count];
    Arrays.fill(chars, c);
    return new String(chars);
  }

  private static LoaderOptions options(int limit) {
    LoaderOptions options = new LoaderOptions();
    options.setCodePointLimit(limit);
    return options;
  }

  private static String message(int limit) {
    return "The incoming YAML document exceeds the limit: " + limit + " code points.";
  }

  private static void assertLimitExceeded(int limit, final CountingReader reader, long bound) {
    final Yaml yaml = new Yaml(options(limit));
    YAMLException e = assertThrows(YAMLException.class, () -> yaml.load(reader));
    assertEquals(message(limit), e.getMessage());
    assertTrue("Too much input was read before the limit fired: " + reader.charsRead(),
        reader.charsRead() < bound);
  }

  @Test
  public void unclosedDoubleQuotedFromReader() {
    assertLimitExceeded(LIMIT, new CountingReader("\"", 'A', 1_000_000, ""), READ_BOUND);
  }

  @Test
  public void unclosedSingleQuotedFromReader() {
    assertLimitExceeded(LIMIT, new CountingReader("'", 'A', 1_000_000, ""), READ_BOUND);
  }

  @Test
  public void closedDoubleQuotedFromReader() {
    assertLimitExceeded(LIMIT, new CountingReader("\"", 'A', 1_000_000, "\"\n"), READ_BOUND);
  }

  @Test
  public void longPlainScalarFromReader() {
    assertLimitExceeded(LIMIT, new CountingReader("", 'A', 1_000_000, "\n"), READ_BOUND);
  }

  @Test
  public void longCommentFromReader() {
    assertLimitExceeded(LIMIT, new CountingReader("# ", 'A', 1_000_000, "\nfoo\n"), READ_BOUND);
  }

  @Test
  public void unclosedDoubleQuotedFromString() {
    final String input = "\"" + repeat('A', 1_000_000);
    final Yaml yaml = new Yaml(options(LIMIT));
    YAMLException e = assertThrows(YAMLException.class, () -> yaml.load(input));
    assertEquals(message(LIMIT), e.getMessage());
  }

  @Test
  public void defaultLimitStopsReadingEarly() {
    final CountingReader reader = new CountingReader("\"", 'A', 10_000_000, "");
    final Yaml yaml = new Yaml(new LoaderOptions());
    YAMLException e = assertThrows(YAMLException.class, () -> yaml.load(reader));
    assertEquals(message(3145728), e.getMessage());
    assertTrue("Too much input was read before the limit fired: " + reader.charsRead(),
        reader.charsRead() < 3 * 1024 * 1024 + 1024 + 3 * 1024);
  }

  @Test
  public void maxIntLimitDoesNotOverflow() {
    String input = "\"" + repeat('A', 100_000) + "\"";
    Object result = new Yaml(options(Integer.MAX_VALUE)).load(input);
    assertEquals(100_000, ((String) result).length());
  }

  @Test
  public void exactLimitDocuments() {
    Iterator<Object> iter1 =
        new Yaml(options(8)).loadAll(new StringReader("---\nfoo\n---\nbarbar\n")).iterator();
    assertEquals("foo", iter1.next());
    assertEquals("barbar", iter1.next());
    assertFalse(iter1.hasNext());

    Iterator<Object> iter2 =
        new Yaml(options(7)).loadAll(new StringReader("foo\n...\n---\nbar\n")).iterator();
    assertEquals("foo", iter2.next());
    assertEquals("bar", iter2.next());
    assertFalse(iter2.hasNext());
  }

  @Test
  public void handBuiltPipelineIsProtected() {
    final CountingReader reader = new CountingReader("\"", 'A', 1_000_000, "");
    final Parser parser = new ParserImpl(new StreamReader(reader), options(LIMIT));
    YAMLException e = assertThrows(YAMLException.class, () -> {
      while (parser.getEvent() != null) {
        // drain events
      }
    });
    assertEquals(message(LIMIT), e.getMessage());
    assertTrue("Too much input was read before the limit fired: " + reader.charsRead(),
        reader.charsRead() < READ_BOUND);
  }
}
