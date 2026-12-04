const get = (id) => document.getElementById(id);
const icon = (name) => '<svg aria-hidden="true"><use href="#i-' + name + '"></use></svg>';
const photoSource = get('photo').querySelector('img').getAttribute('src');
const presets = [
  { id: 'none', name: '无滤镜' },
  { id: 'soft', name: '柔光胶片', group: 'film', grade: 'sepia(.30) saturate(.87) contrast(.84) brightness(1.15)' },
  { id: 'white', name: '日光白', group: 'natural', grade: 'saturate(1.14) contrast(1.06) brightness(1.13)' },
  { id: 'green', name: '森林绿', group: 'natural', grade: 'sepia(.11) hue-rotate(14deg) saturate(1.23) contrast(1.09)' },
  { id: 'amber', name: '琥珀', group: 'film', grade: 'sepia(.44) saturate(1.32) contrast(.93) brightness(1.06)' },
  { id: 'slate', name: '冷调', group: 'natural', grade: 'hue-rotate(-18deg) saturate(.73) contrast(1.16) brightness(.98)' },
  { id: 'mist', name: '雾银', group: 'mono', grade: 'grayscale(1) contrast(.83) brightness(1.15)' },
  { id: 'silver', name: '银盐', group: 'mono', grade: 'grayscale(1) contrast(1.26) brightness(.96)' },
];
const groups = [
  ['all', '全部'], ['natural', '自然'], ['film', '胶片'], ['mono', '黑白'],
];
const neutral = { id: 'none', strength: 0, exposure: 0 };
const defaultStrength = 70;
let saved = { ...neutral };
let draft = { ...neutral };
let undo = [];
let redo = [];
let strengthByPreset = new Map();
let tool = 'filter';
let category = 'all';
let editing = true;
let comparing = false;
let menuOpen = false;
let renderedCategory;
let rangeStart;

const currentPreset = () => presets.find((preset) => preset.id === draft.id);

function renderPreview() {
  const state = editing ? draft : saved;
  const preset = presets.find((item) => item.id === state.id);
  const photo = get('photo');
  photo.style.setProperty('--base', 'brightness(' + (comparing ? 1 : 2 ** (state.exposure * .5)) + ')');
  photo.style.setProperty('--grade', preset.grade || 'brightness(1)');
  photo.style.setProperty('--strength', comparing ? 0 : state.strength / 100);
  get('compare').setAttribute('aria-pressed', comparing);
  get('original-label').hidden = !comparing;
}

function renderShelf() {
  if (renderedCategory !== category) {
    const filtered = presets.filter((preset) => preset.id === 'none' || category === 'all' || preset.group === category);
    get('shelf').replaceChildren(...filtered.map((preset) => {
      const button = document.createElement('button');
      const art = preset.grade
        ? '<img src="' + photoSource + '" alt="" draggable="false" style="filter:' + preset.grade + '">'
        : '<span class="blank-art">' + icon('off') + '</span>';
      button.className = 'card';
      button.dataset.preset = preset.id;
      button.innerHTML = '<span class="card-art">' + art + '<span class="card-mark">' +
        icon('check') + '</span></span><span>' + preset.name + '</span>';
      button.addEventListener('click', () => {
        const strength = preset.id === 'none' ? 0 : strengthByPreset.get(preset.id) ?? defaultStrength;
        commit({ ...draft, id: preset.id, strength });
      });
      return button;
    }));
    renderedCategory = category;
    get('shelf').scrollLeft = 0;
  }
  get('categories').querySelectorAll('button').forEach((button) => {
    button.setAttribute('aria-pressed', button.dataset.category === category);
  });
  get('shelf').querySelectorAll('button').forEach((button) => {
    button.setAttribute('aria-pressed', button.dataset.preset === draft.id);
  });
}

function setRange(input, value, formatted) {
  input.value = value;
  const fill = (value - Number(input.min)) / (Number(input.max) - Number(input.min)) * 100;
  input.parentElement.style.setProperty('--fill', fill + '%');
  get(input.id + '-value').value = formatted;
}

function render() {
  get('editor-top').hidden = !editing;
  get('editor-panel').hidden = !editing;
  get('preview-top').hidden = editing;
  get('preview-panel').hidden = editing;
  get('undo').disabled = !undo.length;
  get('redo').disabled = !redo.length;
  get('tool-name').textContent = tool === 'filter' ? '滤镜' : '光线';
  get('tool-icon').setAttribute('href', tool === 'filter' ? '#i-filter' : '#i-sun');
  get('panel-current').textContent = tool === 'filter' && draft.id !== 'none' ? currentPreset().name : '';
  get('tool').setAttribute('aria-expanded', menuOpen);
  get('tool-menu').hidden = !menuOpen;
  get('filter-panel').hidden = tool !== 'filter';
  get('light-panel').hidden = tool !== 'light';
  get('strength').disabled = draft.id === 'none';
  setRange(get('strength'), draft.strength, draft.id === 'none' ? '—' : String(draft.strength));
  setRange(get('exposure'), draft.exposure, draft.exposure.toFixed(1));
  document.querySelectorAll('[data-tool]').forEach((button) => {
    button.setAttribute('aria-pressed', button.dataset.tool === tool);
  });
  const scene = comparing ? 'compare' : menuOpen ? 'menu' : editing && tool === 'filter'
    ? (draft.id === 'none' ? 'empty' : 'applied') : '';
  document.querySelectorAll('[data-scene]').forEach((button) => {
    button.setAttribute('aria-pressed', button.dataset.scene === scene);
  });
  renderShelf();
  renderPreview();
}

function rememberStrength(state) {
  if (state.id !== 'none') strengthByPreset.set(state.id, state.strength);
}

function commit(next, previous = draft) {
  const changed = ['id', 'strength', 'exposure'].some((key) => previous[key] !== next[key]);
  if (changed) {
    undo.push(previous);
    redo = [];
  }
  draft = next;
  comparing = false;
  rememberStrength(draft);
  render();
}

function moveHistory(from, to) {
  if (!from.length) return;
  to.push(draft);
  draft = from.pop();
  comparing = false;
  rememberStrength(draft);
  render();
}

function bindRange(input, key) {
  input.addEventListener('input', () => {
    rangeStart ??= draft;
    draft = { ...draft, [key]: Number(input.value) };
    comparing = false;
    render();
  });
  input.addEventListener('change', () => {
    if (rangeStart) commit(draft, rangeStart);
    rangeStart = undefined;
  });
}

function bindComparison() {
  const button = get('compare');
  const set = (value) => {
    comparing = value;
    render();
  };
  button.addEventListener('pointerdown', (event) => {
    if (!event.isPrimary || event.button !== 0) return;
    event.preventDefault();
    button.setPointerCapture(event.pointerId);
    set(true);
  });
  ['pointerup', 'pointercancel', 'lostpointercapture'].forEach((event) => {
    button.addEventListener(event, () => set(false));
  });
  button.addEventListener('keydown', (event) => {
    if (event.key !== ' ' && event.key !== 'Enter') return;
    event.preventDefault();
    if (!event.repeat) set(true);
  });
  button.addEventListener('keyup', (event) => {
    if (event.key === ' ' || event.key === 'Enter') set(false);
  });
  button.addEventListener('blur', () => set(false));
  window.addEventListener('blur', () => set(false));
}

function finish(save) {
  if (save) saved = { ...draft };
  editing = false;
  comparing = false;
  menuOpen = false;
  render();
}

function openEditor(activeTool = 'light') {
  draft = { ...saved };
  undo = [];
  redo = [];
  rangeStart = undefined;
  strengthByPreset = new Map();
  rememberStrength(draft);
  category = 'all';
  tool = activeTool;
  editing = true;
  comparing = false;
  menuOpen = false;
  renderedCategory = undefined;
  render();
}

function showScene(scene) {
  saved = { ...neutral };
  openEditor(scene === 'menu' ? 'light' : 'filter');
  if (scene === 'applied' || scene === 'compare') {
    commit({ ...draft, id: 'soft', strength: defaultStrength });
  }
  comparing = scene === 'compare';
  menuOpen = scene === 'menu';
  render();
}

get('categories').replaceChildren(...groups.map(([id, name]) => {
  const button = document.createElement('button');
  button.textContent = name;
  button.dataset.category = id;
  button.addEventListener('click', () => {
    category = id;
    comparing = false;
    render();
  });
  return button;
}));
get('tool').addEventListener('click', () => {
  menuOpen = !menuOpen;
  comparing = false;
  render();
});
document.querySelectorAll('[data-tool]').forEach((button) => {
  button.addEventListener('click', () => {
    tool = button.dataset.tool;
    menuOpen = false;
    render();
    get('tool').focus();
  });
});
document.addEventListener('click', (event) => {
  if (!menuOpen || event.target.closest('#tool, #tool-menu, #theme-control, [data-scene]')) return;
  menuOpen = false;
  render();
  if (event.target.closest('#phone')) {
    event.preventDefault();
    event.stopPropagation();
  }
}, true);
document.addEventListener('keydown', (event) => {
  if (event.key !== 'Escape') return;
  if (menuOpen) {
    menuOpen = false;
    get('tool').focus();
    render();
  } else if (comparing) {
    comparing = false;
    render();
  } else if (editing) {
    finish(false);
  }
});
get('shelf').addEventListener('wheel', (event) => {
  const shelf = get('shelf');
  if (event.deltaX || shelf.scrollWidth <= shelf.clientWidth) return;
  shelf.scrollLeft += event.deltaY;
  event.preventDefault();
}, { passive: false });
get('theme-control').addEventListener('click', () => {
  const button = get('theme-control');
  const dark = get('phone').dataset.theme === 'light';
  get('phone').dataset.theme = dark ? 'dark' : 'light';
  button.setAttribute('aria-pressed', dark);
  button.setAttribute('aria-label', dark ? '切换浅色外观' : '切换深色外观');
  get('theme-icon').setAttribute('href', dark ? '#i-sun' : '#i-moon');
});
document.querySelectorAll('[data-scene]').forEach((button) => {
  button.addEventListener('click', () => showScene(button.dataset.scene));
});
get('cancel').addEventListener('click', () => finish(false));
get('done').addEventListener('click', () => finish(true));
get('edit').addEventListener('click', () => openEditor());
get('undo').addEventListener('click', () => moveHistory(undo, redo));
get('redo').addEventListener('click', () => moveHistory(redo, undo));
bindRange(get('strength'), 'strength');
bindRange(get('exposure'), 'exposure');
bindComparison();
showScene('applied');
