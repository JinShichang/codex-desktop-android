// Reads the fingerprint-verified patched module from stdin. The Python adapter
// test supplies it; no app, browser profile, network, or user input is touched.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const source = fs.readFileSync(0, 'utf8');
const panel = source.slice(source.indexOf('function tq(e)'), source.indexOf('function tG(e)'));
assert(panel.startsWith('function tq(e)'));

class Motion {
  constructor(value) { this.value = value; }
  get() { return typeof this.value === 'function' ? this.value() : this.value; }
  isAnimating() { return false; }
}
const read = value => value instanceof Motion ? value.get() : value;
let open = true;
let direction = 'ltr';
const progress = new Motion(1);
const tR = { s1: 'open', sJ: 'progress' };
const jsx = (type, props) => ({ type, props });
const context = vm.createContext({
  i: { c: size => Array(size).fill(Symbol.for('react.memo_cache_sentinel')) },
  c: { gh: () => ({ get() {}, set() {} }), Ul: key => key === tR.s1 ? open : key === tR.sJ ? progress : false },
  p: { u: null }, tR, tr: { A: () => ({ locale: direction }) },
  tB: { b: locale => locale }, tD: { El: 'peek' },
  d: { useState: initial => [typeof initial === 'function' ? initial() : initial, () => {}],
    useRef: value => ({ current: value }), cloneElement: (element, props) => ({ ...element, props: { ...element.props, ...props } }) },
  F: { L() {} },
  D: { G: (input, map) => new Motion(() => map ? map(Array.isArray(input) ? input.map(read) : read(input)) : input()) },
  r: { jsx, jsxs: jsx }, o: { P: { div: 'motion.div', aside: 'motion.aside' } },
  s: { $: (...classes) => classes.filter(Boolean).join(' ') },
  tN: { hh: 260, I$: (width, shell) => Math.min(width, shell) },
  M: {}, tT: { $: 'resizer' }, tG: value => `${value}px`,
});
vm.runInContext(panel, context);
const viewport = new Motion(320);
const width = new Motion(320);
const navigation = { type: 'real-navigation', props: { onClick: 'original', onContextMenu: 'original' } };
const props = { androidOverlay: true, androidParked: false, appearance: 'default', framed: true,
  hasPageSurface: true, leftPanelWidth: width, shellWidth: new Motion(900), children: navigation,
  collapsible: true, keepVisibleWhenCollapsed: false, isResizing: false, minimumWidth: 260,
  onResizingChange() {}, reserveTitlebar: true, resizable: true, viewportWidth: viewport, visibleWidth: width };
const render = changes => context.tq({ ...props, ...changes });

for (const rtl of [false, true]) {
  direction = rtl ? 'rtl' : 'ltr';
  for (let cycle = 0; cycle < 8; cycle++) {
    for (const fraction of [0, 0.1, 0.25, 0.5, 0.75, 1, 0.75, 0.5, 0.1, 0]) {
      progress.value = fraction;
      viewport.value = fraction * width.get();
      const aside = render();
      const style = aside.props.style;
      assert.equal(style.position, 'absolute');
      assert.equal(style.insetInlineStart, 0);
      assert.equal(style.zIndex, 41);
      assert.equal(style.backgroundColor, 'var(--color-surface)');
      assert.equal(read(style.width), '320px', 'aside width remains fixed during motion');
      assert.equal(read(style.x), (viewport.get() - width.get()) * (rtl ? -1 : 1));
      assert.equal(aside.props.children[0].props.children.props.children, navigation, 'real navigation is retained');
      assert.equal(read(aside.props.children[0].props.children.props.style.opacity), fraction);
      assert(aside.props.children[1], 'original resize handle retained');
    }
  }
}
open = false;
const parked = render({ androidParked: true });
assert.equal(parked.props.inert, true);
assert.equal(parked.props['aria-hidden'], true);
assert.equal(parked.props.style.visibility, 'hidden');
assert.equal(parked.props.style.pointerEvents, 'none');
open = true;
assert.equal(render().props.inert, undefined, 'reopen restores interactions');
assert.equal(render().props['aria-hidden'], undefined);
// Rotation/window resizing recalculates static panel geometry, keeping slide
// endpoints local. The upstream sizing function remains in charge.
width.value = 290;
viewport.value = 145;
assert.equal(read(render().props.style.width), '290px');
assert.equal(read(render().props.style.x), 145);
const plain = render({ androidOverlay: false });
assert.equal(plain.props.style.width, viewport, 'non-navigation panel keeps upstream width motion');
assert.equal(plain.props.style.position, undefined);
assert.equal(plain.props.style.x, undefined);

const decision = source.match(/ey=(e7&&[^;]+?)&&\(0,r.jsx\)\(tq,\{androidOverlay:([^,]+),androidParked:([^,]+),framed:tr/);
assert(decision);
const responsive = source.match(/tX=([^,]+),tY=([^;]+);eO\[31\]/);
assert(responsive);
for (const eB of [false, true]) {
  assert.equal(Function('eM', 'eB', 'tX', 'return ' + responsive[2])({ androidNavigation: true }, eB, true), false,
    'real navigation Activity stays visible on the hydrated client');
}
const compute = Function('e7','tY','tn','t_','t$','e$','eM','eO','tq','eJ',
  'return (' + decision[1] + ') ? (' + decision[3] + ')?"inert":"active":"absent"');
const cache = [], type = {}, children = {}, slot = { androidNavigation: true };
const state = (visible, animating, dragging, child = children, nav = slot) =>
  compute(!!child, false, false, visible, animating, dragging, nav, cache, type, child);
assert.equal(state(false, false, false), 'absent', 'never pre-mount');
assert.equal(state(true, false, false), 'active');
cache[187] = { type }; cache[179] = children;
assert.equal(state(false, true, false), 'active');
assert.equal(state(false, false, true), 'active');
assert.equal(state(false, false, false), 'inert');
assert.equal(state(true, false, false), 'active');
assert.equal(state(false, false, false, null), 'absent');
assert.equal(state(false, false, false, {}), 'absent', 'route replacement unmounts old tree');
assert.equal(state(false, false, false, children, {}), 'absent', 'other left panels are not cached');

const rootWidth = source.match(/nx=([^;]+);eO\[115\]/)[1];
const getRootWidth = Function('eM','eB','t3', 'return ' + rootWidth);
const backing = source.match(/n_=(.+?);eO\[123\]/)[1];
const getBacking = Function('eM','e1','tI','return ' + backing);
const content = source.match(/P=function\(e\)\{(.+?)\},eO\[61\]/)[1];
const contentWidth = Function('e','tX','M','tj','tO','a','to',content);
const math = { Y: (size, fraction, closed) => closed + (size - closed) * fraction };
for (const frame of [0, 0.1, 0.5, 0.9, 1]) {
  assert.equal(getRootWidth(slot, false, new Motion(frame * 320)), '0px');
  assert.equal(contentWidth([900,320,frame,0,0], true, math, value => value, value => value, 0, 1), 900);
  assert.equal(getBacking(slot, null, true), false);
}
const oldMotion = new Motion(160);
// Exercise the compiled slot expression with the same memo cache across
// navigation. Changing only the URL must invalidate an incompatible slot.
const mode = source.match(/,androidChat=(.+?),G=\(0,c\.Ul\)/)[1];
const factory = source.match(/,(x\[8\]!==S\|\|x\[9\]!==P.+?:s=x\[15\]),x\[16\]/)[1];
const createSlot = Function('C','S','x','q','u','r','d','yE',
  'P','O','T','Q','const A=null,j="normal",androidChat='+mode+';let s;'+factory+';return s');
const memo = [];
function visit(pathname, contextual, enabled = true, rail = false, expanded = true, fixed = false) {
  const router = { B6(pattern, path) {
    assert.equal(pattern, '/local/:conversationId');
    return /^\/local\/[^/]+\/?$/.exec(path);
  }};
  return createSlot({pathname}, contextual, memo, enabled, router, {jsx}, {}, 'nav', rail, expanded, fixed, {zT:48});
}
// Persistent rails occupy real space even at zero open progress.
for (const path of ['/', '/local/abc']) {
  for (const expanded of [false, true, false]) {
    const rail = visit(path, null, true, true, expanded);
    assert.equal(rail.keepVisibleWhenCollapsed, true);
    assert.equal(rail.androidNavigation, false, 'persistent rail must reserve space');
    const reserved = new Motion(expanded ? 320 : 48);
    assert.equal(getRootWidth(rail, false, reserved), reserved);
    assert.equal(contentWidth([450,320,+expanded,0,0], rail.androidNavigation, math,
      value => value, value => value, 48, 1), 450 - reserved.get());
  }
  assert.equal(visit(path, null, true, false, false, true).androidNavigation, false);
  assert.equal(visit(path).androidNavigation, true);
}
const home = visit('/');
assert.equal(home.androidNavigation, true);
assert.equal(visit('/local/abc'), home);
for (const path of ['/settings', '/settings/general', '/settings/connections/ssh',
                    '/plugins', '/projects', '/local/abc/details', '/future']) {
  const other = visit(path);
  assert.equal(other.androidNavigation, false, path);
  assert.equal(getRootWidth(other,false,oldMotion), oldMotion);
  assert.equal(getBacking(other,null,true), true);
  assert.equal(state(false,false,false,children,other), 'absent');
  assert.equal(visit('/local/abc').androidNavigation, true);
}
assert.equal(visit('/', {settings:true}).androidNavigation, false);
assert.equal(visit('/local/abc', {}, false), undefined);
assert.equal(visit('/').androidNavigation, true);
assert.equal(getRootWidth({}, false, oldMotion), oldMotion);
assert.equal(getBacking({}, null, true), true);
assert.equal(contentWidth([900,320,0.5,0,0], false, math, value => value, value => value, 0, 1), 740);
console.log('PASS: reviewed sidebar real component, LTR/RTL motion, parked/reopen/routes, rotation, fixed root/content and non-navigation panels');
