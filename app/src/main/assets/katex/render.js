'use strict';

// Only the packaged renderer runs. Expressions enter as text nodes, never as HTML or script.
for (const node of document.querySelectorAll('.formula[data-edge]')) {
    const source = node.textContent;
    const edge = Number(node.dataset.edge);
    try {
        katex.render(source.slice(edge, source.length - edge), node, {
            displayMode: node.classList.contains('display'),
            trust: false, throwOnError: true, strict: 'ignore', maxExpand: 300, maxSize: 8
        });
        node.dataset.source = source;
        node.classList.remove('source');
    } catch (error) {
        node.textContent = source;
    }
}

// Copy the original delimiters and TeX, including when a selection starts inside a fraction.
document.addEventListener('copy', event => {
    const selection = getSelection();
    if (!event.clipboardData || !selection || selection.isCollapsed) return;
    const range = selection.getRangeAt(0).cloneRange();
    const formula = node => (node instanceof Element ? node : node.parentElement).closest('.formula[data-source]');
    const first = formula(range.startContainer);
    const last = formula(range.endContainer);
    if (first) range.setStartBefore(first);
    if (last) range.setEndAfter(last);
    const fragment = range.cloneContents();
    const formulas = fragment.querySelectorAll('.formula[data-source]');
    if (!formulas.length) return;
    for (const node of formulas) node.textContent = node.dataset.source;
    event.clipboardData.setData('text/plain', fragment.textContent);
    event.preventDefault();
});
