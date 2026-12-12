/**
 * EDS Block: scada-status
 * Self-contained vanilla JS block that fetches SCADA incidents from Apache Sling
 * (/content/scada/incidents.1.json) with automatic fallback to a local JSON snapshot
 * for offline or GitHub Pages viewing, and decorates a public-facing Plant Status
 * banner and filterable incident list.
 */

import { readBlockConfig } from '../../scripts/aem-eds.js';

const DEFAULT_ENDPOINT = 'http://localhost:8080/content/scada/incidents.1.json';
const DEFAULT_FALLBACK = './data/incidents-snapshot.json';
const DEFAULT_TITLE = 'Plant Operations Status';
const FETCH_TIMEOUT_MS = 2500;

const EMBEDDED_FALLBACK = {
  'jcr:primaryType': 'sling:OrderedFolder',
  'sling:resourceType': 'scada/components/dashboard',
  'inc-001': {
    'jcr:primaryType': 'nt:unstructured',
    'sling:resourceType': 'scada/components/incident',
    assetId: 'COMP-04',
    severity: 'CRITICAL',
    alertMessage: 'High Discharge Pressure (145 PSI)',
    aiSop:
      '1. Verify suction valve position. 2. Check cooling water flow. 3. Initiate controlled bypass if pressure exceeds 150 PSI.',
  },
  'inc-1797040526': {
    'jcr:primaryType': 'nt:unstructured',
    'sling:resourceType': 'scada/components/incident',
    assetId: 'PUMP-02',
    severity: 'WARNING',
    alertMessage: 'Elevated Bearing Temperature (78.0 C) and Cavitation Noise',
    aiSop:
      '1. Inspect suction strainer differential pressure for partial blockage. 2. Verify lube oil level and cooling jacket flow rate. 3. Schedule vibration spectrum check and prepare standby pump PUMP-03.',
  },
};

const SEVERITY_RANK = {
  CRITICAL: 0,
  WARNING: 1,
};

/**
 * Mirrors ScadaIncidentModel.getPriorityLevel() for consistent presentation.
 * @param {string} severity
 * @returns {string}
 */
export function getPriorityLevel(severity) {
  const normalized = String(severity || '').trim().toUpperCase();
  if (normalized === 'CRITICAL') return 'P1 - IMMEDIATE DISPATCH';
  if (normalized === 'WARNING') return 'P2 - SCHEDULED CHECK';
  return 'P3 - NORMAL';
}

/**
 * Parses an Apache Sling `.1.json` folder payload into a sorted array of incident objects.
 * Ignores JCR/Sling metadata keys (`jcr:*`, `sling:*`).
 * @param {Record<string, unknown>} payload
 * @returns {Array<{id: string, assetId: string, severity: string, priorityLevel: string, escalated: boolean, alertMessage: string, aiSop: string}>}
 */
export function parseSlingIncidents(payload) {
  if (!payload || typeof payload !== 'object') return [];

  const incidents = [];
  Object.entries(payload).forEach(([key, value]) => {
    if (key.startsWith('jcr:') || key.startsWith('sling:')) return;
    if (!value || typeof value !== 'object' || Array.isArray(value)) return;
    if (!value.assetId && !value.alertMessage && !value.severity) return;

    const severity = String(value.severity || 'NORMAL').trim().toUpperCase();
    incidents.push({
      id: key,
      assetId: String(value.assetId || key),
      severity,
      priorityLevel: getPriorityLevel(severity),
      escalated: severity === 'CRITICAL',
      alertMessage: String(value.alertMessage || 'No alert message provided.'),
      aiSop: String(value.aiSop || ''),
    });
  });

  incidents.sort((a, b) => {
    const rankA = SEVERITY_RANK[a.severity] ?? 2;
    const rankB = SEVERITY_RANK[b.severity] ?? 2;
    if (rankA !== rankB) return rankA - rankB;
    return b.id.localeCompare(a.id);
  });

  return incidents;
}

/**
 * Computes the overall Plant Status summary from parsed incidents.
 * @param {Array<{severity: string}>} incidents
 * @returns {{state: 'operational' | 'degraded' | 'critical', label: string, headline: string, counts: {total: number, critical: number, warning: number}}}
 */
export function computePlantStatus(incidents) {
  const list = Array.isArray(incidents) ? incidents : [];
  let critical = 0;
  let warning = 0;

  list.forEach((inc) => {
    if (inc.severity === 'CRITICAL') critical += 1;
    else if (inc.severity === 'WARNING') warning += 1;
  });

  const counts = { total: list.length, critical, warning };

  if (critical > 0) {
    return {
      state: 'critical',
      label: 'CRITICAL DEGRADATION',
      headline: `${critical} Critical Incident${critical === 1 ? '' : 's'} Requiring Immediate Dispatch`,
      counts,
    };
  }

  if (warning > 0) {
    return {
      state: 'degraded',
      label: 'PARTIAL DEGRADATION',
      headline: `${warning} Active Warning${warning === 1 ? '' : 's'} Under Monitoring`,
      counts,
    };
  }

  return {
    state: 'operational',
    label: 'ALL SYSTEMS OPERATIONAL',
    headline: 'No Active SCADA Incidents Reported',
    counts,
  };
}

/**
 * Fetches JSON with an AbortController timeout so offline pages never stall.
 * @param {string} url
 * @param {number} timeoutMs
 */
async function fetchJsonWithTimeout(url, timeoutMs = FETCH_TIMEOUT_MS) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    const response = await fetch(url, {
      headers: { Accept: 'application/json' },
      signal: controller.signal,
    });
    if (!response.ok) {
      throw new Error(`HTTP ${response.status}`);
    }
    return await response.json();
  } finally {
    clearTimeout(timer);
  }
}

/**
 * Loads incident data from live Apache Sling, falling back to local snapshot JSON,
 * and finally an embedded snapshot if run from a restricted file:// origin.
 * @param {string} endpoint
 * @param {string} fallbackUrl
 */
async function loadIncidentData(endpoint, fallbackUrl) {
  try {
    const data = await fetchJsonWithTimeout(endpoint);
    return {
      source: 'live',
      sourceLabel: 'Live Apache Sling',
      sourceUrl: endpoint,
      incidents: parseSlingIncidents(data),
    };
  } catch (liveErr) {
    try {
      const snapshot = await fetchJsonWithTimeout(fallbackUrl, 3000);
      return {
        source: 'snapshot',
        sourceLabel: 'Offline Snapshot (Static / GitHub Pages)',
        sourceUrl: fallbackUrl,
        incidents: parseSlingIncidents(snapshot),
      };
    } catch (snapshotErr) {
      return {
        source: 'embedded',
        sourceLabel: 'Embedded Fallback Snapshot',
        sourceUrl: fallbackUrl,
        incidents: parseSlingIncidents(EMBEDDED_FALLBACK),
      };
    }
  }
}

/**
 * Derives the base Sling folder URL from an endpoint like
 * `http://localhost:8080/content/scada/incidents.1.json`.
 * @param {string} endpoint
 * @returns {string}
 */
function getIncidentBaseUrl(endpoint) {
  return endpoint.replace(/\.1\.json(?:\?.*)?$/i, '').replace(/\/+$/, '');
}

/**
 * Small DOM helper to create an element with className and optional textContent.
 */
function el(tag, className, text) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text !== undefined && text !== null) node.textContent = String(text);
  return node;
}

/**
 * Builds an accessible incident list item element.
 */
function createIncidentCard(incident, baseUrl, isLive) {
  const li = el('li', `scada-incident-item severity-${incident.severity.toLowerCase()}`);
  li.dataset.severity = incident.severity;

  const article = el('article', 'scada-incident-card');

  const header = el('div', 'scada-incident-header');
  const titleWrap = el('div', 'scada-incident-title-wrap');
  const assetTitle = el('h3', 'scada-asset-id', incident.assetId);
  const metaLine = el('div', 'scada-incident-meta');
  metaLine.append(
    el('span', 'scada-node-id', incident.id),
    el('span', 'scada-meta-sep', '·'),
    el('span', 'scada-priority', incident.priorityLevel),
  );
  titleWrap.append(assetTitle, metaLine);

  const badge = el('span', 'scada-severity-badge', incident.severity);
  header.append(titleWrap, badge);

  const message = el('p', 'scada-alert-message', incident.alertMessage);

  article.append(header, message);

  if (incident.aiSop) {
    const sopDetails = el('details', 'scada-sop');
    if (incident.escalated) sopDetails.open = true;
    sopDetails.append(
      el('summary', 'scada-sop-summary', 'AI Recommended SOP'),
      el('p', 'scada-sop-body', incident.aiSop),
    );
    article.append(sopDetails);
  }

  if (isLive && baseUrl) {
    const footer = el('div', 'scada-incident-footer');
    const htmlLink = el('a', 'scada-link', 'Open HTL Page (.html)');
    htmlLink.href = `${baseUrl}/${encodeURIComponent(incident.id)}.html`;
    htmlLink.target = '_blank';
    htmlLink.rel = 'noopener noreferrer';

    const modelLink = el('a', 'scada-link', 'Sling Model (.model.json)');
    modelLink.href = `${baseUrl}/${encodeURIComponent(incident.id)}.model.json`;
    modelLink.target = '_blank';
    modelLink.rel = 'noopener noreferrer';

    footer.append(htmlLink, modelLink);
    article.append(footer);
  }

  li.append(article);
  return li;
}

/**
 * Decorates the `scada-status` EDS block.
 * @param {Element} block
 */
export default async function decorate(block) {
  const config = readBlockConfig(block);
  const endpoint = config.endpoint || DEFAULT_ENDPOINT;
  const fallback = config.fallback || DEFAULT_FALLBACK;
  const title = config.title || DEFAULT_TITLE;
  const baseUrl = getIncidentBaseUrl(endpoint);

  let activeFilter = 'ALL';

  async function render() {
    block.textContent = '';

    const loading = el('div', 'scada-loading', 'Fetching plant telemetry from Apache Sling…');
    block.append(loading);

    const result = await loadIncidentData(endpoint, fallback);
    const status = computePlantStatus(result.incidents);
    const updatedAt = new Date().toLocaleTimeString([], {
      hour: '2-digit',
      minute: '2-digit',
      second: '2-digit',
    });

    block.textContent = '';

    // 1. Public-facing Plant Status Banner
    const banner = el('section', `scada-status-banner status-${status.state}`);
    banner.setAttribute('aria-label', title);

    const bannerTop = el('div', 'scada-banner-top');
    const statusGroup = el('div', 'scada-status-group');
    const pill = el('div', 'scada-status-pill');
    pill.append(el('span', 'scada-status-dot'), el('span', null, status.label));

    const heading = el('h2', 'scada-banner-headline', status.headline);
    const subline = el('p', 'scada-banner-subline', `${title} · Last updated ${updatedAt}`);
    statusGroup.append(pill, heading, subline);

    const kpiGroup = el('div', 'scada-kpi-group');
    const kpis = [
      { label: 'Active', value: status.counts.total, cls: '' },
      { label: 'Critical', value: status.counts.critical, cls: 'kpi-critical' },
      { label: 'Warning', value: status.counts.warning, cls: 'kpi-warning' },
    ];
    kpis.forEach(({ label, value, cls }) => {
      const card = el('div', `scada-kpi ${cls}`.trim());
      card.append(el('span', 'scada-kpi-label', label), el('span', 'scada-kpi-value', value));
      kpiGroup.append(card);
    });

    bannerTop.append(statusGroup, kpiGroup);

    const bannerBar = el('div', 'scada-banner-bar');
    const sourceBadge = el('span', `scada-source-badge source-${result.source}`);
    sourceBadge.textContent = `Source: ${result.sourceLabel}`;

    const refreshBtn = el('button', 'scada-refresh-btn', 'Refresh Status');
    refreshBtn.type = 'button';
    refreshBtn.addEventListener('click', () => {
      render();
    });

    bannerBar.append(sourceBadge, refreshBtn);
    banner.append(bannerTop, bannerBar);

    // 2. Severity Filter Toolbar
    const toolbar = el('div', 'scada-toolbar');
    const filterGroup = el('div', 'scada-filter-group');
    filterGroup.setAttribute('role', 'group');
    filterGroup.setAttribute('aria-label', 'Filter plant incidents by severity');

    const countSummary = el('div', 'scada-visible-count');

    const filters = [
      { key: 'ALL', label: `All (${status.counts.total})` },
      { key: 'CRITICAL', label: `Critical (${status.counts.critical})` },
      { key: 'WARNING', label: `Warning (${status.counts.warning})` },
    ];

    const list = el('ul', 'scada-incident-list');
    const emptyState = el('div', 'scada-empty-state', 'No incidents match the selected severity filter.');

    const items = result.incidents.map((incident) =>
      createIncidentCard(incident, baseUrl, result.source === 'live'),
    );
    items.forEach((item) => list.append(item));

    const filterButtons = [];

    function applyFilter(filterKey) {
      activeFilter = filterKey;
      let visibleCount = 0;

      items.forEach((item) => {
        const matches = filterKey === 'ALL' || item.dataset.severity === filterKey;
        item.hidden = !matches;
        if (matches) visibleCount += 1;
      });

      filterButtons.forEach((btn) => {
        const isSelected = btn.dataset.filter === filterKey;
        btn.classList.toggle('is-active', isSelected);
        btn.setAttribute('aria-pressed', String(isSelected));
      });

      countSummary.textContent = `Showing ${visibleCount} of ${items.length} incident${items.length === 1 ? '' : 's'}`;
      emptyState.hidden = visibleCount > 0;
    }

    filters.forEach(({ key, label }) => {
      const btn = el('button', 'scada-filter-btn', label);
      btn.type = 'button';
      btn.dataset.filter = key;
      btn.addEventListener('click', () => applyFilter(key));
      filterButtons.push(btn);
      filterGroup.append(btn);
    });

    toolbar.append(filterGroup, countSummary);

    block.append(banner, toolbar, list, emptyState);
    applyFilter(activeFilter);
  }

  await render();
}
