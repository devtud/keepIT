using keepITCore.Infrastructure;
using Microsoft.Extensions.Options;
using NetVips;

namespace keepITCore.Service
{
    /// <summary>
    /// Stores uploaded images on disk under a caller-supplied directory. Defense in depth for
    /// uploads: the client's filename is never used (a fresh GUID name is generated) and the file's
    /// <em>content</em> must carry a known image signature — an extension check alone would let a
    /// renamed script or HTML file onto the disk. Like a note's images, a picture is re-encoded to
    /// drop its metadata: a phone photo carries the GPS position it was taken at.
    /// </summary>
    public class ImageService(IOptions<MediaOptions> options)
    {
        /// <summary>
        /// Validates the file's magic bytes and, if it's a real image, writes it without its
        /// metadata to <paramref name="uploadDir"/> under a generated name.
        /// </summary>
        /// <param name="file">The uploaded file.</param>
        /// <param name="uploadDir">The absolute directory to write into (must already exist).</param>
        /// <param name="ct">Cancellation token.</param>
        /// <returns>The generated filename, or null when the content is not a recognized image.</returns>
        public async Task<string?> Upload(IFormFile file, string uploadDir, CancellationToken ct)
        {
            await using (var probe = file.OpenReadStream())
            {
                if (!await LooksLikeImageAsync(probe, ct))
                    return null;
            }

            using var upload = new MemoryStream();
            await file.CopyToAsync(upload, ct);
            if (Strip(upload.ToArray()) is not { } stripped) return null;

            // Don't trust the client filename — generate our own, extension included.
            var fileName = $"{Guid.NewGuid():N}{stripped.Extension}";
            await File.WriteAllBytesAsync(Path.Combine(uploadDir, fileName), stripped.Content, ct);

            return fileName;
        }

        /// <summary>
        /// Removes the metadata from a stored picture, in place. The format stays, since the file's
        /// extension names it, and so does the name, which the account points at.
        /// </summary>
        /// <param name="path">The stored picture.</param>
        /// <param name="ct">Cancellation token.</param>
        /// <returns>Whether it was rewritten; false when it is gone, clean already or unreadable.</returns>
        public async Task<bool> StripStoredAsync(string path, CancellationToken ct)
        {
            if (!File.Exists(path)) return false;
            var stored = await File.ReadAllBytesAsync(path, ct);
            try
            {
                using var header = Pictures.Open(stored);
                if (!Pictures.HasMetadata(header)) return false;
            }
            catch (VipsException)
            {
                return false;
            }

            if (Strip(stored) is not { } stripped) return false;

            // Aside and moved into place: a reader never sees half a picture.
            var tmp = $"{path}.{Guid.NewGuid():N}.tmp";
            try
            {
                await File.WriteAllBytesAsync(tmp, stripped.Content, ct);
                File.Move(tmp, path, overwrite: true);
            }
            catch
            {
                File.Delete(tmp);
                throw;
            }
            return true;
        }

        /// <summary>
        /// The picture upright and without metadata, in the format it came in: a PNG or WebP keeps its
        /// transparency. A GIF is returned as it is: re-encoding would lose its animation, and it has
        /// no place for a camera's metadata.
        /// </summary>
        /// <param name="picture">The picture's bytes.</param>
        /// <returns>The bytes and the extension for them; null when it can't be read or is too large.</returns>
        private (byte[] Content, string Extension)? Strip(byte[] picture)
        {
            try
            {
                using var stored = Pictures.Open(picture);
                if ((long)stored.Width * stored.Height > options.Value.MaxImagePixels) return null;

                var format = Pictures.FormatOf(stored);
                if (format == "gif") return (picture, ".gif");

                using var upright = stored.Autorot();
                return format switch
                {
                    "png" => (upright.PngsaveBuffer(keep: Enums.ForeignKeep.Icc), ".png"),
                    "webp" => (upright.WebpsaveBuffer(keep: Enums.ForeignKeep.Icc), ".webp"),
                    _ => (upright.JpegsaveBuffer(q: Pictures.JpegQuality, keep: Enums.ForeignKeep.Icc), ".jpg"),
                };
            }
            catch (VipsException)
            {
                return null;
            }
        }

        /// <summary>
        /// True when the stream starts with a JPEG, PNG, GIF, or WebP signature — the formats the
        /// profile-image endpoint accepts. Shared with <see cref="NoteMediaProcessor"/> so note
        /// attachments are validated against the same signature table.
        /// </summary>
        internal static async Task<bool> LooksLikeImageAsync(Stream stream, CancellationToken ct)
        {
            var header = new byte[12];
            var read = await stream.ReadAtLeastAsync(header, header.Length, throwOnEndOfStream: false, ct);

            // JPEG: FF D8 FF
            if (read >= 3 && header[0] == 0xFF && header[1] == 0xD8 && header[2] == 0xFF)
                return true;
            // PNG: 89 'P' 'N' 'G' 0D 0A 1A 0A
            if (read >= 8 && header[0] == 0x89 && header[1] == 'P' && header[2] == 'N' && header[3] == 'G'
                && header[4] == 0x0D && header[5] == 0x0A && header[6] == 0x1A && header[7] == 0x0A)
                return true;
            // GIF: "GIF87a" / "GIF89a"
            if (read >= 6 && header[0] == 'G' && header[1] == 'I' && header[2] == 'F'
                && header[3] == '8' && (header[4] == '7' || header[4] == '9') && header[5] == 'a')
                return true;
            // WebP: "RIFF" <size> "WEBP"
            if (read >= 12 && header[0] == 'R' && header[1] == 'I' && header[2] == 'F' && header[3] == 'F'
                && header[8] == 'W' && header[9] == 'E' && header[10] == 'B' && header[11] == 'P')
                return true;

            return false;
        }
    }
}
