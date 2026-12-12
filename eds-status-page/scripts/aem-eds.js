/**
 * Lightweight Adobe Edge Delivery Services (EDS) runtime.
 * Zero frameworks — handles section/block decoration, per-block CSS/JS loading,
 * and eager reveal for fast Largest Contentful Paint (LCP).
 */

const loadedStyles = new Set();

/**
 * Normalizes a string into a camelCase property key (EDS toCamelCase convention).
 * @param {string} name
 * @returns {string}
 */
export function toCamelCase(name) {
  return String(name || '')
    .trim()
    .toLowerCase()
    .replace(/[^a-z0-9]+(.)/g, (_, chr) => chr.toUpperCase());
}

/**
 * Extracts key/value configuration rows authored inside an EDS block table.
 * @param {Element} block
 * @returns {Record<string, string>}
 */
export function readBlockConfig(block) {
  const config = {};
  block.querySelectorAll(':scope > div').forEach((row) => {
    const cols = [...row.children];
    if (cols.length >= 2) {
      const key = toCamelCase(cols[0].textContent);
      const value = cols[1].textContent.trim();
      if (key) {
        config[key] = value;
      }
    }
  });
  return config;
}

/**
 * Dynamically loads a CSS file once and resolves when loaded (or on error so UI never hangs).
 * @param {string} href
 * @returns {Promise<void>}
 */
export function loadCSS(href) {
  return new Promise((resolve) => {
    if (loadedStyles.has(href) || document.head.querySelector(`link[href="${href}"]`)) {
      loadedStyles.add(href);
      resolve();
      return;
    }
    const link = document.createElement('link');
    link.rel = 'stylesheet';
    link.href = href;
    link.addEventListener('load', () => {
      loadedStyles.add(href);
      resolve();
    });
    link.addEventListener('error', () => {
      resolve();
    });
    document.head.append(link);
  });
}

/**
 * Marks top-level children of <main> as EDS sections.
 * @param {Element} main
 */
export function decorateSections(main) {
  main.querySelectorAll(':scope > div').forEach((section) => {
    section.classList.add('section');
    section.dataset.sectionStatus = 'initialized';
  });
}

/**
 * Identifies block elements inside sections and annotates them with EDS metadata.
 * @param {Element} main
 * @returns {Element[]}
 */
export function decorateBlocks(main) {
  const blocks = [];
  main.querySelectorAll('div.section > div[class]').forEach((block) => {
    const blockName = block.classList[0];
    if (!blockName || blockName.endsWith('-wrapper')) return;

    const wrapper = document.createElement('div');
    wrapper.className = `${blockName}-wrapper`;
    block.parentElement.insertBefore(wrapper, block);
    wrapper.append(block);

    block.classList.add('block');
    block.dataset.blockName = blockName;
    block.dataset.blockStatus = 'initialized';
    blocks.push(block);
  });
  return blocks;
}

/**
 * Loads a block's co-located CSS and JS module and executes its default decorate(block) function.
 * @param {Element} block
 */
export async function loadBlock(block) {
  const status = block.dataset.blockStatus;
  if (status === 'loading' || status === 'loaded') return;

  const { blockName } = block.dataset;
  block.dataset.blockStatus = 'loading';

  try {
    const cssLoaded = loadCSS(`./blocks/${blockName}/${blockName}.css`);
    const mod = await import(`../blocks/${blockName}/${blockName}.js`);
    await cssLoaded;

    if (mod && typeof mod.default === 'function') {
      await mod.default(block);
    }
    block.dataset.blockStatus = 'loaded';
  } catch (err) {
    block.dataset.blockStatus = 'error';
    // eslint-disable-next-line no-console
    console.error(`Failed to load EDS block "${blockName}":`, err);
  }
}

/**
 * Bootstraps the page following EDS eager/lazy loading phases.
 */
async function loadPage() {
  const main = document.querySelector('main');
  if (!main) {
    document.body.classList.add('appear');
    return;
  }

  decorateSections(main);
  const blocks = decorateBlocks(main);

  // Reveal above-the-fold semantic HTML immediately for optimal LCP
  document.body.classList.add('appear');

  await Promise.all(blocks.map((block) => loadBlock(block)));

  main.querySelectorAll(':scope > div.section').forEach((section) => {
    section.dataset.sectionStatus = 'loaded';
  });
}

if (typeof document !== 'undefined') {
  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', loadPage);
  } else {
    loadPage();
  }
}
