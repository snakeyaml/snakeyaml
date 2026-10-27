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
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.StringReader;
import org.junit.Test;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.error.MarkedYAMLException;

/**
 * The data window of StreamReader must grow without copying the whole window on every read.
 */
public class StreamReaderWindowTest {

  @Test(timeout = 5000)
  public void longTokenLoadsInLinearTime() {
    String input = "\"" + CodePointLimitStreamingTest.repeat('A', 16_000_000) + "\"";
    LoaderOptions options = new LoaderOptions();
    options.setCodePointLimit(Integer.MAX_VALUE);
    Object result = new Yaml(options).load(new StringReader(input));
    assertEquals(16_000_000, ((String) result).length());
  }

  @Test
  public void peekAcrossManyUpdatesIsCorrect() {
    StringBuilder data = new StringBuilder();
    for (int i = 0; i < 10_000; i++) {
      data.append("0123456789");
    }
    StreamReader reader = new StreamReader(new StringReader(data.toString()));
    // peek one step further at a time, like the scanner does
    for (int i = 0; i < 100_000; i++) {
      assertEquals("at " + i, '0' + i % 10, reader.peek(i));
    }
    reader.forward(50_000);
    assertEquals('0', reader.peek());
    assertEquals('5', reader.peek(49_995));
  }

  @Test
  public void errorSnippetAfterManyUpdates() {
    final String input = "a: " + CodePointLimitStreamingTest.repeat('b', 10_000) + "\n- x\n";
    MarkedYAMLException e =
        assertThrows(MarkedYAMLException.class, () -> new Yaml().load(new StringReader(input)));
    assertTrue(e.getMessage(), e.getMessage().contains("- x"));
  }
}
