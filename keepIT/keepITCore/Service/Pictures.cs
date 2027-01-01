using NetVips;

namespace keepITCore.Service;

/// <summary>
/// The few picture operations keepIT needs, on libvips. Opening reads only the header; the pixels are
/// decoded when something is made of them, so a broken picture can fail as late as that
/// (<see cref="VipsException"/>). Only the first frame of an animation is ever read.
/// </summary>
internal static class Pictures
{
    public const int JpegQuality = 88;

    private static readonly double[] White = [255, 255, 255];

    static Pictures()
    {
        // libvips keeps recent operations, pixels included, in case they are asked for again. Here
        // none ever is, so that is only memory.
        Cache.Max = 0;
    }

    /// <summary>The picture, from its header. A file that was cut off fails rather than ending in grey.</summary>
    public static Image Open(byte[] picture) => Image.NewFromBuffer(picture, failOn: Enums.FailOn.Truncated);

    /// <summary>"jpeg", "png", "gif" or "webp", as libvips recognised it.</summary>
    public static string FormatOf(Image image) => ((string)image.Get("vips-loader")).Split("load")[0];

    /// <summary>Whether it carries what a camera or an editor writes about a photo, like its GPS position.</summary>
    public static bool HasMetadata(Image image) =>
        image.Contains("exif-data") || image.Contains("xmp-data") || image.Contains("iptc-data");

    /// <summary>
    /// The picture upright, in sRGB, and no larger than <paramref name="edge"/> on its longer side
    /// (never enlarged). A large JPEG is shrunk while it is decoded, so it never is in memory whole.
    /// </summary>
    public static Image Fit(byte[] picture, int edge) => Image.ThumbnailBuffer(
        picture, edge, height: edge, size: Enums.Size.Down, outputProfile: "srgb", failOn: Enums.FailOn.Truncated);

    /// <summary>A JPEG without metadata. It has no transparency, so transparent areas become white, as on paper.</summary>
    public static byte[] Jpeg(Image image)
    {
        using var rgb = image.Colourspace(Enums.Interpretation.Srgb);
        if (!rgb.HasAlpha()) return Encode(rgb);
        using var flat = rgb.Flatten(background: White);
        return Encode(flat);
    }

    private static byte[] Encode(Image image) => image.JpegsaveBuffer(q: JpegQuality, keep: Enums.ForeignKeep.None);
}
