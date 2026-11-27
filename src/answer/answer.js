(() => {
  'use strict';
  const target = document.getElementById('answer');
  const md = window.markdownit({ html: false, breaks: true, linkify: false });
  const markers = [
    { open: '\\[', close: '\\]', display: true },
    { open: '$$', close: '$$', display: true },
    { open: '\\(', close: '\\)', display: false },
    { open: '$', close: '$', display: false }
  ];

  function unescapedClose(text, close, from) {
    for (let at = text.indexOf(close, from); at >= 0; at = text.indexOf(close, at + close.length)) {
      let slashes = 0;
      for (let prev = at - 1; text[prev] === '\\'; prev--) slashes++;
      if (slashes % 2 === 0) return at;
    }
    return -1;
  }

  function inlineMath(state, silent) {
    const start = state.pos;
    const text = state.src;
    const marker = markers.find(candidate => text.startsWith(candidate.open, start));
    if (!marker) return false;
    const begin = start + marker.open.length;
    const end = unescapedClose(text, marker.close, begin);
    if (end <= begin || end + marker.close.length > state.posMax) return false;
    const formula = text.slice(begin, end);
    if (marker.open === '$' && (/^\s|\s$|[\r\n]/.test(formula) || /^\d/.test(text[end + 1] || ''))) return false;
    if (!silent) {
      const token = state.push(marker.display ? 'math_block_sofi' : 'math_inline_sofi', '', 0);
      token.content = formula.trim();
    }
    state.pos = end + marker.close.length;
    return true;
  }

  function blockMath(state, first, last, silent) {
    const initial = state.bMarks[first] + state.tShift[first];
    if (state.sCount[first] - state.blkIndent >= 4) return false;
    const line = state.src.slice(initial, state.eMarks[first]);
    const marker = markers.find(candidate => candidate.display && line.startsWith(candidate.open));
    if (!marker) return false;
    let formula = line.slice(marker.open.length);
    let final = first;
    while (final < last) {
      const close = unescapedClose(formula, marker.close, 0);
      if (close >= 0) {
        if (formula.slice(close + marker.close.length).trim()) return false;
        if (!silent) {
          const token = state.push('math_block_sofi', '', 0);
          token.block = true;
          token.map = [first, final + 1];
          token.content = formula.slice(0, close).trim();
          state.line = final + 1;
        }
        return true;
      }
      final++;
      if (final < last) formula += '\n' + state.src.slice(state.bMarks[final], state.eMarks[final]);
    }
    return false;
  }

  function renderMath(tokens, index, displayMode) {
    const formula = tokens[index].content;
    if (!formula || formula.length > 8000) return '<code class="math-fallback">' + md.utils.escapeHtml(formula) + '</code>';
    try {
      return window.katex.renderToString(formula, { displayMode, throwOnError: true, trust: false, maxExpand: 200, maxSize: 30 });
    } catch {
      return '<code class="math-fallback">' + md.utils.escapeHtml(formula) + '</code>';
    }
  }

  md.inline.ruler.before('escape', 'math_sofi', inlineMath);
  md.block.ruler.before('fence', 'math_sofi', blockMath, { alt: ['paragraph', 'reference', 'blockquote', 'list'] });
  md.renderer.rules.math_inline_sofi = (tokens, index) => renderMath(tokens, index, false);
  md.renderer.rules.math_block_sofi = (tokens, index) => renderMath(tokens, index, true);
  md.renderer.rules.image = (tokens, index) => md.utils.escapeHtml(tokens[index].content);

  window.sofiRender = base64 => {
    const text = new TextDecoder().decode(Uint8Array.from(atob(base64), char => char.charCodeAt(0)));
    target.innerHTML = md.render(text);
    return true;
  };
  window.sofiHeight = () => target.getBoundingClientRect().height;
})();
