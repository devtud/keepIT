using System.Text.RegularExpressions;

namespace keepITCore.Notes;

/// <summary>
/// Merges two edits of the same text, line by line: what <see cref="ChecklistMerge"/> is for a
/// checklist. An edit that says what text it started from (<c>UpdateNoteDto.BodyBase</c>) is applied
/// to the note as it is now, so two people writing in different parts of a note both keep their
/// words. Where both changed the same line, its words are merged the same way. Only where both changed
/// the same words do both versions stay, one after the other: a line too many is easily deleted, and a
/// paragraph silently replaced is gone.
/// <para>
/// Said per line: one that was there before stays if <em>both</em> kept it, and whatever either of them
/// wrote stays. So nothing written is lost, and a line that one of them corrected or removed doesn't
/// come back because the other was busy next to it.
/// </para>
/// </summary>
public static partial class TextMerge
{
    /// <summary>
    /// The largest comparison made line by line, in line pairs. Past it the differing middle counts as
    /// one change, so a note of nothing but line breaks can't keep the server busy.
    /// </summary>
    private const int MaxCells = 4_000_000;

    /// <summary>One change to the base: its lines <c>[Start, End)</c> became <paramref name="Lines"/>.</summary>
    private readonly record struct Hunk(int Start, int End, string[] Lines);

    /// <summary>Applies the change from <paramref name="before"/> to <paramref name="mine"/> to <paramref name="current"/>.</summary>
    /// <param name="before">The text the edit started from.</param>
    /// <param name="mine">The text the edit made of it.</param>
    /// <param name="current">The text as it is now.</param>
    /// <returns>The merged text; null when it is empty.</returns>
    public static string? Merge(string? before, string? mine, string? current)
    {
        before ??= "";
        mine ??= "";
        current ??= "";
        if (current == before || current == mine) return NullIfEmpty(mine);
        if (mine == before) return NullIfEmpty(current);

        var baseLines = Lines(before);
        var theirs = new Side(baseLines, Lines(current));
        var ours = new Side(baseLines, Lines(mine));

        var merged = new List<string>();
        for (var i = 0; i < baseLines.Length; i++)
        {
            AddBoth(merged, theirs.Before[i], ours.Before[i]);
            if (!theirs.Gone[i] && !ours.Gone[i]) merged.Add(baseLines[i]);
            else if (theirs.Instead[i] is [var their] && ours.Instead[i] is [var our] && MergeWords(baseLines[i], their, our) is { } line)
                merged.Add(line);
            else AddBoth(merged, theirs.Instead[i], ours.Instead[i]);
        }
        AddBoth(merged, theirs.Before[^1], ours.Before[^1]);
        return NullIfEmpty(string.Join('\n', merged));
    }

    /// <summary>What one side did to each line of the base.</summary>
    private sealed class Side
    {
        /// <summary>Lines added ahead of the base's line; the last entry is for the end.</summary>
        public List<string>?[] Before { get; }

        /// <summary>What a changed line became. A run of changed lines is matched up in order.</summary>
        public List<string>?[] Instead { get; }

        /// <summary>Whether the line was changed or removed.</summary>
        public bool[] Gone { get; }

        public Side(string[] baseLines, string[] lines)
        {
            Before = new List<string>?[baseLines.Length + 1];
            Instead = new List<string>?[baseLines.Length];
            Gone = new bool[baseLines.Length];
            foreach (var hunk in Diff(baseLines, lines))
            {
                if (hunk.Start == hunk.End) { Before[hunk.Start] = [.. hunk.Lines]; continue; }

                for (var i = hunk.Start; i < hunk.End; i++) Gone[i] = true;
                for (var i = 0; i < hunk.Lines.Length; i++)
                    (Instead[Math.Min(hunk.Start + i, hunk.End - 1)] ??= []).Add(hunk.Lines[i]);
                // A text too long to compare line by line arrives as one change, unchanged lines and all.
                for (var i = hunk.Start; i < hunk.End; i++)
                    if (Instead[i] is [var same] && same == baseLines[i]) (Gone[i], Instead[i]) = (false, null);
            }
        }
    }

    /// <summary>Whether two changes touch the same words; two insertions at one point do.</summary>
    private static bool Overlap(Hunk a, Hunk b)
    {
        if (a.Start == a.End && b.Start == b.End) return a.Start == b.Start;
        return a.Start < b.End && b.Start < a.End;
    }

    /// <summary>Whether <paramref name="a"/> goes first: at the same word, an insertion precedes a change of the word.</summary>
    private static bool Before(Hunk a, Hunk b) => a.Start < b.Start || (a.Start == b.Start && a.End < b.End);

    /// <summary><paramref name="words"/> with the changes made, which are in order and don't overlap.</summary>
    private static List<string> Apply(string[] words, List<Hunk> hunks)
    {
        var result = new List<string>();
        var at = 0;
        foreach (var hunk in hunks)
        {
            result.AddRange(words[at..hunk.Start]);
            result.AddRange(hunk.Lines);
            at = hunk.End;
        }
        result.AddRange(words[at..]);
        return result;
    }

    /// <summary>A line both sides changed, merged word by word; null when both changed the same words.</summary>
    private static string? MergeWords(string before, string theirs, string ours)
    {
        var words = Words(before);
        var their = Diff(words, Words(theirs));
        // What both did is done once.
        var our = Diff(words, Words(ours)).Where(o => !their.Any(t => Same(t, o))).ToList();
        if (our.Any(o => their.Any(t => Clash(t, o)))) return null;

        var all = their.Concat(our).ToList();
        all.Sort((a, b) => Before(a, b) ? -1 : Before(b, a) ? 1 : 0);
        return string.Concat(Apply(words, all));
    }

    private static bool Same(Hunk a, Hunk b) => a.Start == b.Start && a.End == b.End && a.Lines.SequenceEqual(b.Lines);

    /// <summary>
    /// Whether two changes to a line's words get in each other's way: they touch the same words, or one
    /// removes the very words the other wrote next to, which would leave half a sentence.
    /// </summary>
    private static bool Clash(Hunk a, Hunk b) =>
        Overlap(a, b) || ((a.End == b.Start || b.End == a.Start) && (a.Lines.Length == 0 || b.Lines.Length == 0));

    /// <summary>A line as its words, the spaces between them, and every other character by itself.</summary>
    private static string[] Words(string line) => WordPattern().Matches(line).Select(m => m.Value).ToArray();

    // A surrogate pair first, or half of one emoji could be merged with half of another.
    [GeneratedRegex(@"[\uD800-\uDBFF][\uDC00-\uDFFF]|\w+|\s+|.", RegexOptions.Singleline)]
    private static partial Regex WordPattern();

    /// <summary>Adds what both wrote at one place, the lines they begin and end with only once.</summary>
    /// <remarks>When one version holds the other whole, it is the only one needed.</remarks>
    private static void AddBoth(List<string> merged, List<string>? theirs, List<string>? ours)
    {
        if (theirs is null || ours is null) { merged.AddRange(theirs ?? ours ?? []); return; }
        string theirText = string.Join('\n', theirs), ourText = string.Join('\n', ours);
        if (ourText.Contains(theirText, StringComparison.Ordinal)) { merged.AddRange(ours); return; }
        if (theirText.Contains(ourText, StringComparison.Ordinal)) { merged.AddRange(theirs); return; }

        var shorter = Math.Min(theirs.Count, ours.Count);
        var head = 0;
        while (head < shorter && theirs[head] == ours[head]) head++;
        var tail = 0;
        while (tail < shorter - head && theirs[^(tail + 1)] == ours[^(tail + 1)]) tail++;

        merged.AddRange(theirs.Take(theirs.Count - tail));
        merged.AddRange(ours.Skip(head));
    }

    /// <summary>The changes that turn <paramref name="from"/> into <paramref name="to"/>, in order.</summary>
    private static List<Hunk> Diff(string[] from, string[] to)
    {
        var head = 0;
        while (head < from.Length && head < to.Length && from[head] == to[head]) head++;
        var tail = 0;
        while (tail < from.Length - head && tail < to.Length - head && from[^(tail + 1)] == to[^(tail + 1)]) tail++;

        int n = from.Length - head - tail, m = to.Length - head - tail;
        if (n == 0 && m == 0) return [];
        if (n == 0 || m == 0 || (long)n * m > MaxCells)
            return [new Hunk(head, head + n, to[head..(head + m)])];

        // The longest run of common lines, from the end, so the walk below goes forward.
        var common = new int[n + 1, m + 1];
        for (var i = n - 1; i >= 0; i--)
            for (var j = m - 1; j >= 0; j--)
                common[i, j] = from[head + i] == to[head + j]
                    ? common[i + 1, j + 1] + 1
                    : Math.Max(common[i + 1, j], common[i, j + 1]);

        var hunks = new List<Hunk>();
        int a = 0, b = 0, startA = 0, startB = 0;
        void Close()
        {
            if (a > startA || b > startB)
                hunks.Add(new Hunk(head + startA, head + a, to[(head + startB)..(head + b)]));
        }
        while (a < n && b < m)
        {
            if (from[head + a] == to[head + b])
            {
                Close();
                startA = ++a;
                startB = ++b;
            }
            else if (common[a + 1, b] >= common[a, b + 1]) a++;
            else b++;
        }
        a = n;
        b = m;
        Close();
        return hunks;
    }

    /// <summary>The text's lines; none for an empty text, so writing into an empty note is an insertion.</summary>
    private static string[] Lines(string text) => text.Length == 0 ? [] : text.Split('\n');

    private static string? NullIfEmpty(string text) => text.Length == 0 ? null : text;
}
