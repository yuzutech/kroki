package io.kroki.server.decode;

import io.kroki.server.decode.transcoder.deflate.OutputStreamProtected;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.Deflater;
import java.util.zip.InflaterInputStream;

public class Zlib {

  public static byte[] compress(byte[] source) {
    Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION);
    deflater.setInput(source);
    deflater.finish();

    byte[] buffer = new byte[2048];
    int compressedLength = deflater.deflate(buffer);
    byte[] result = new byte[compressedLength];
    System.arraycopy(buffer, 0, result, 0, compressedLength);
    return result;
  }

  /**
   * The maximum size, in bytes, of a decompressed source (same limit as the PlantUML decoder).
   * A few kilobytes of deflated data can inflate to several megabytes (about 1000 times the compressed size),
   * the limit protects the server against this kind of "decompression bomb" sent in a URL.
   */
  public static final int MAX_DECOMPRESSED_SIZE = OutputStreamProtected.MAX_OUTPUT_SIZE;

  public static String decompress(byte[] source) throws IOException {
    return decompress(source, MAX_DECOMPRESSED_SIZE);
  }

  static String decompress(byte[] source, int maxSize) throws IOException {
    try (InflaterInputStream input = new InflaterInputStream(new ByteArrayInputStream(source));
         ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
      byte[] data = new byte[2048];
      int index;
      while ((index = input.read(data, 0, data.length)) != -1) {
        // stop inflating as soon as the limit is exceeded, the whole content must never be held in memory
        if (buffer.size() + index > maxSize) {
          throw new DecompressedSizeExceededException(maxSize);
        }
        buffer.write(data, 0, index);
      }
      return buffer.toString();
    }
  }

  public static class DecompressedSizeExceededException extends IOException {

    private final int maxSize;

    public DecompressedSizeExceededException(int maxSize) {
      super("The decompressed content exceeds " + maxSize + " bytes.");
      this.maxSize = maxSize;
    }

    public int getMaxSize() {
      return maxSize;
    }
  }
}
