package io.kroki.server.decode;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.Deflater;

import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.assertj.core.api.AssertionsForClassTypes.assertThatThrownBy;

public class ZlibTest {

  @Test
  public void should_compress_decompress() throws IOException {
    String source = "digraph G {Hello->World; World->Hello;}";
    byte[] compressed = Zlib.compress(source.getBytes(StandardCharsets.UTF_8));
    String decompress = Zlib.decompress(compressed);
    assertThat(decompress).isEqualTo(source);
  }

  @Test
  public void should_decompress_a_content_as_large_as_the_limit() throws IOException {
    String source = "a".repeat(4096);
    byte[] compressed = Zlib.compress(source.getBytes(StandardCharsets.UTF_8));
    assertThat(Zlib.decompress(compressed, 4096)).isEqualTo(source);
  }

  @Test
  public void should_reject_a_content_larger_than_the_limit() {
    byte[] compressed = Zlib.compress("a".repeat(4097).getBytes(StandardCharsets.UTF_8));
    assertThatThrownBy(() -> Zlib.decompress(compressed, 4096))
      .isInstanceOf(Zlib.DecompressedSizeExceededException.class)
      .hasMessage("The decompressed content exceeds 4096 bytes.");
  }

  @Test
  public void should_reject_a_decompression_bomb() {
    // 4 MB of zeros deflate to about 4 kB, it fits in a URL
    byte[] compressed = deflate(new byte[4 * 1024 * 1024]);
    assertThat(compressed.length).isLessThan(8192);
    assertThatThrownBy(() -> Zlib.decompress(compressed))
      .isInstanceOf(Zlib.DecompressedSizeExceededException.class);
  }

  // Zlib.compress truncates the output to 2048 bytes
  static byte[] deflate(byte[] source) {
    Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION);
    deflater.setInput(source);
    deflater.finish();
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    byte[] buffer = new byte[2048];
    while (!deflater.finished()) {
      output.write(buffer, 0, deflater.deflate(buffer));
    }
    deflater.end();
    return output.toByteArray();
  }
}
