// SPDX-License-Identifier: Apache-2.0
package ppcli.output;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSerializer;
import java.io.PrintStream;
import java.time.LocalDate;

/**
 * JSON output ({@code --format json}): pretty-printed, nulls kept, dates as {@code yyyy-mm-dd}, numbers as exact
 * decimals.
 * Result records serialize with their component names.
 */
public final class Json {
  private static final Gson GSON = new GsonBuilder()
      .setPrettyPrinting()
      .serializeNulls()
      .disableHtmlEscaping()
      .registerTypeAdapter(LocalDate.class,
          (JsonSerializer<LocalDate>) (date, type, context) -> new JsonPrimitive(date.toString()))
      .create();

  private Json() {}

  /** Serializes {@code value} to a JSON string. */
  public static String toJson(final Object value) {
    return GSON.toJson(value);
  }

  /** Prints {@code value} as JSON. */
  public static void print(final PrintStream out, final Object value) {
    out.println(toJson(value));
  }
}
