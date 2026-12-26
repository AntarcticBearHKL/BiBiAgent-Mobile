package com.biibiagent.app;

import android.content.Context;
import android.graphics.Canvas;
import android.text.Layout;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.style.ReplacementSpan;
import android.util.AttributeSet;
import android.widget.TextView;

/**
 * TextView that implements inter-character justification the way Android's
 * own Minikin/TextLine justification does: wrapped lines are re-shaped with
 * extra tracking between glyph clusters. Glyph outlines are never scaled or
 * distorted.
 */
final class JustifiedTextView extends TextView {
    private Layout cachedSourceLayout;
    private StaticLayout[] cachedLineLayouts;
    private int cachedLayoutWidth = -1;
    private float cachedTextSize = -1.0f;
    private float cachedLetterSpacing = Float.NaN;
    private int cachedLineCount = -1;
    private int cachedTextColor = 0;

    JustifiedTextView(Context context) {
        super(context);
    }

    JustifiedTextView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    JustifiedTextView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    private void clearLineCache() {
        this.cachedSourceLayout = null;
        this.cachedLineLayouts = null;
        this.cachedLayoutWidth = -1;
        this.cachedLineCount = -1;
    }

    /** Rebuild justified lines after an inline image/emote finishes loading. */
    void invalidateLineCache() {
        clearLineCache();
        invalidate();
    }

    @Override // android.widget.TextView
    protected void onTextChanged(CharSequence text, int start, int lengthBefore, int lengthAfter) {
        super.onTextChanged(text, start, lengthBefore, lengthAfter);
        clearLineCache();
    }

    @Override // android.view.View
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        clearLineCache();
    }

    private void ensureLineLayouts(Layout layout, CharSequence text) {
        float letterSpacing = getPaint().getLetterSpacing();
        float textSize = getPaint().getTextSize();
        int textColor = getCurrentTextColor();
        if (this.cachedSourceLayout == layout
                && this.cachedLayoutWidth == layout.getWidth()
                && this.cachedLineCount == layout.getLineCount()
                && this.cachedTextSize == textSize
                && this.cachedLetterSpacing == letterSpacing
                && this.cachedTextColor == textColor) {
            return;
        }
        int lineCount = layout.getLineCount();
        StaticLayout[] lines = new StaticLayout[lineCount];
        int width = layout.getWidth();
        if (width > 0) {
            for (int i = 0; i < lineCount - 1; i++) {
                lines[i] = buildJustifiedLine(layout, text, i, width);
            }
        }
        this.cachedSourceLayout = layout;
        this.cachedLayoutWidth = width;
        this.cachedLineCount = lineCount;
        this.cachedTextSize = textSize;
        this.cachedLetterSpacing = letterSpacing;
        this.cachedTextColor = textColor;
        this.cachedLineLayouts = lines;
    }

    private StaticLayout buildJustifiedLine(Layout layout, CharSequence text, int line, int layoutWidth) {
        int rawStart = layout.getLineStart(line);
        int rawEnd = layout.getLineEnd(line);
        if (rawEnd <= rawStart || rawEnd > text.length()) {
            return null;
        }
        char lastChar = text.charAt(rawEnd - 1);
        if (lastChar == '\n' || lastChar == '\r') {
            return null;
        }
        int start = rawStart;
        int end = trimLineEndSpaces(text, rawStart, rawEnd);
        if (end - start < 2) {
            return null;
        }
        if (Character.codePointCount(text, start, end) < 2) {
            return null;
        }
        if (layout.getParagraphDirection(line) != Layout.DIR_LEFT_TO_RIGHT) {
            return null;
        }
        // Keep lines with emoji or inline emote images on the original TextView
        // layout so color-emoji / ReplacementSpan drawing is never disturbed by
        // re-shaping a justified copy of the line.
        if (hasEmojiOrReplacement(text, start, end)) {
            return null;
        }
        float lineLeft = layout.getLineLeft(line);
        if (Math.abs(lineLeft) > 0.5f) {
            return null;
        }
        float targetWidth = layoutWidth - lineLeft;
        if (targetWidth <= 1.0f) {
            return null;
        }
        TextPaint basePaint = new TextPaint(getPaint());
        int buildWidth = Math.max(1, (int) Math.ceil(targetWidth * 4.0f + 16.0f));
        StaticLayout baseLayout = buildSingleLine(text, start, end, basePaint, buildWidth);
        if (baseLayout == null || baseLayout.getLineCount() < 1) {
            return null;
        }
        float baseWidth = baseLayout.getLineWidth(0);
        float slack = targetWidth - baseWidth;
        if (slack <= 0.5f) {
            return null;
        }
        float baseLetterSpacing = basePaint.getLetterSpacing();
        TextPaint probePaint = new TextPaint(basePaint);
        probePaint.setLetterSpacing(baseLetterSpacing + 0.5f);
        StaticLayout probeLayout = buildSingleLine(text, start, end, probePaint, buildWidth);
        if (probeLayout == null || probeLayout.getLineCount() < 1) {
            return null;
        }
        float deltaPerHalfEm = probeLayout.getLineWidth(0) - baseWidth;
        if (deltaPerHalfEm <= 0.01f) {
            return null;
        }
        float extraEm = 0.5f * slack / deltaPerHalfEm;
        if (extraEm <= 0.0f || extraEm > 0.4f) {
            return null;
        }
        TextPaint linePaint = new TextPaint(basePaint);
        linePaint.setLetterSpacing(baseLetterSpacing + extraEm);
        StaticLayout justified = buildSingleLine(text, start, end, linePaint, buildWidth);
        if (justified == null || justified.getLineCount() < 1) {
            return null;
        }
        float error = targetWidth - justified.getLineWidth(0);
        if (Math.abs(error) > 0.5f) {
            float adjusted = extraEm + 0.5f * error / deltaPerHalfEm;
            if (adjusted > 0.0f && adjusted <= 0.4f) {
                linePaint.setLetterSpacing(baseLetterSpacing + adjusted);
                StaticLayout retried = buildSingleLine(text, start, end, linePaint, buildWidth);
                if (retried != null && retried.getLineCount() > 0) {
                    justified = retried;
                }
            }
        }
        return justified;
    }

    private StaticLayout buildSingleLine(CharSequence text, int start, int end, TextPaint paint, int width) {
        try {
            return StaticLayout.Builder.obtain(text, start, end, paint, width)
                    .setIncludePad(getIncludeFontPadding())
                    .setLineSpacing(getLineSpacingExtra(), getLineSpacingMultiplier())
                    .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
                    .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .build();
        } catch (Throwable th) {
            return null;
        }
    }

    private static boolean hasEmojiOrReplacement(CharSequence text, int start, int end) {
        if (text instanceof Spanned) {
            ReplacementSpan[] spans = ((Spanned) text).getSpans(start, end, ReplacementSpan.class);
            if (spans != null && spans.length > 0) return true;
        }
        for (int i = start; i < end; ) {
            int cp = Character.codePointAt(text, i);
            if (isEmojiCodePoint(cp)) return true;
            i += Character.charCount(cp);
        }
        return false;
    }

    private static boolean isEmojiCodePoint(int cp) {
        if (cp == 0x00A9 || cp == 0x00AE || cp == 0x203C || cp == 0x2049
            || cp == 0x2122 || cp == 0x2139) return true;
        if (cp >= 0x2194 && cp <= 0x21AA) return true;
        if (cp >= 0x231A && cp <= 0x23FF) return true;
        if (cp >= 0x2600 && cp <= 0x27BF) return true;
        if (cp >= 0x2B00 && cp <= 0x2BFF) return true;
        if (cp == 0x3030 || cp == 0x303D || cp == 0x3297 || cp == 0x3299) return true;
        if (cp >= 0x1F000 && cp <= 0x1FAFF) return true;
        return cp == 0xFE0F || cp == 0xFE0E || cp == 0x20E3 || cp == 0x200D;
    }

    private static int trimLineEndSpaces(CharSequence text, int start, int end) {
        int out = end;
        while (out > start) {
            char c = text.charAt(out - 1);
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == 0x1680
                    || (c >= 0x2000 && c <= 0x200A && c != 0x2007)
                    || c == 0x205F || c == 0x3000) {
                out--;
            } else {
                break;
            }
        }
        return out;
    }

    @Override // android.widget.TextView, android.view.View
    protected void onDraw(Canvas canvas) {
        Layout layout = getLayout();
        CharSequence text = getText();
        if (layout == null || text == null || layout.getLineCount() <= 1) {
            super.onDraw(canvas);
            return;
        }
        int width = layout.getWidth();
        if (width <= 0) {
            super.onDraw(canvas);
            return;
        }
        TextPaint paint = getPaint();
        paint.setColor(getCurrentTextColor());
        paint.drawableState = getDrawableState();
        ensureLineLayouts(layout, text);
        int lineCount = layout.getLineCount();
        int save = canvas.save();
        canvas.translate(getCompoundPaddingLeft(), getExtendedPaddingTop());
        for (int i = 0; i < lineCount; i++) {
            StaticLayout justified = this.cachedLineLayouts != null && i < this.cachedLineLayouts.length
                    ? this.cachedLineLayouts[i] : null;
            canvas.save();
            canvas.clipRect(0, layout.getLineTop(i), width, layout.getLineBottom(i));
            if (justified != null) {
                float lineLeft = layout.getLineLeft(i);
                float offsetY = layout.getLineBaseline(i) - justified.getLineBaseline(0);
                canvas.translate(lineLeft, offsetY);
                justified.draw(canvas);
            } else {
                layout.draw(canvas);
            }
            canvas.restore();
        }
        canvas.restoreToCount(save);
    }
}
