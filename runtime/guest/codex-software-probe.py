"""Bounded by the caller. Verify llvmpipe GLX or the combined Zink EGL path."""
import ctypes as c
import sys

def function(lib, name, result, *args):
    fn = getattr(lib, name); fn.restype = result; fn.argtypes = list(args); return fn

def zink_egl():
    """Use the same X11 EGL/GLES loader environment as Electron's ANGLE."""
    ptr = c.c_void_p; integer = c.c_int; uint = c.c_uint
    x = c.CDLL('libX11.so.6'); egl = c.CDLL('libEGL.so.1'); gl = c.CDLL('libGLESv2.so.2')
    native = function(x, 'XOpenDisplay', ptr, c.c_char_p)(None)
    if not native: raise RuntimeError('X11 display unavailable')
    display = function(egl, 'eglGetDisplay', ptr, ptr)(native)
    context = surface = None
    initialized = False
    try:
        major = integer(); minor = integer()
        if not function(egl, 'eglInitialize', uint, ptr, c.POINTER(integer), c.POINTER(integer))(display, c.byref(major), c.byref(minor)):
            raise RuntimeError('Cannot initialize X11 EGL')
        initialized = True
        if not function(egl, 'eglBindAPI', uint, uint)(0x30A0):
            raise RuntimeError('Cannot bind the OpenGL ES API')
        attrs = (integer * 13)(0x3033, 1, 0x3040, 4, 0x3024, 8, 0x3023, 8, 0x3022, 8, 0x3021, 8, 0x3038)
        config = ptr(); count = integer()
        if not function(egl, 'eglChooseConfig', uint, ptr, c.POINTER(integer), c.POINTER(ptr), integer, c.POINTER(integer))(display, attrs, c.byref(config), 1, c.byref(count)) or count.value < 1:
            raise RuntimeError('No EGL ES2 pbuffer configuration')
        sizes = (integer * 5)(0x3057, 16, 0x3056, 16, 0x3038)
        surface = function(egl, 'eglCreatePbufferSurface', ptr, ptr, ptr, c.POINTER(integer))(display, config, sizes)
        context_attrs = (integer * 3)(0x3098, 2, 0x3038)
        context = function(egl, 'eglCreateContext', ptr, ptr, ptr, ptr, c.POINTER(integer))(display, config, None, context_attrs)
        if not surface or not context or not function(egl, 'eglMakeCurrent', uint, ptr, ptr, ptr, ptr)(display, surface, surface, context):
            raise RuntimeError('Cannot bind the EGL ES2 context')
        renderer = function(gl, 'glGetString', c.c_char_p, uint)(0x1F01)
        print('EGL OpenGL renderer:', renderer.decode(errors='replace') if renderer else 'unavailable', flush=True)
        if not renderer or b'zink' not in renderer.lower() or b'adreno' not in renderer.lower():
            raise RuntimeError('The selected EGL renderer is not Zink/Adreno')
        function(gl, 'glViewport', None, integer, integer, integer, integer)(0, 0, 16, 16)
        function(gl, 'glClearColor', None, c.c_float, c.c_float, c.c_float, c.c_float)(0, 1, 0, 1)
        function(gl, 'glClear', None, uint)(0x4000)
        pixels = (c.c_ubyte * (16*16*4))()
        function(gl, 'glReadPixels', None, integer, integer, integer, integer, uint, uint, ptr)(0, 0, 16, 16, 0x1908, 0x1401, pixels)
        if function(gl, 'glGetError', uint)() or bytes(pixels) != bytes([0,255,0,255]) * 256:
            raise RuntimeError('Zink EGL pixel readback failed')
        print('PASS: Zink/Adreno EGL pixel readback')
    finally:
        if initialized:
            function(egl, 'eglMakeCurrent', uint, ptr, ptr, ptr, ptr)(display, None, None, None)
            if context: function(egl, 'eglDestroyContext', uint, ptr, ptr)(display, context)
            if surface: function(egl, 'eglDestroySurface', uint, ptr, ptr)(display, surface)
            function(egl, 'eglTerminate', uint, ptr)(display)
        function(x, 'XCloseDisplay', integer, ptr)(native)


def main():
    if sys.argv[1:] == ['--zink-egl']:
        return zink_egl()
    if sys.argv[1:]: raise ValueError('Unknown graphics probe arguments')
    x = c.CDLL('libX11.so.6'); gl = c.CDLL('libGL.so.1')
    ptr = c.c_void_p; integer = c.c_int; ulong = c.c_ulong
    display = function(x, 'XOpenDisplay', ptr, c.c_char_p)(None)
    if not display: raise RuntimeError('X11 display unavailable')
    screen = function(x, 'XDefaultScreen', integer, ptr)(display)
    count = integer()
    attrs = (integer * 9)(0x8010, 4, 0x8011, 1, 8, 8, 9, 8, 0)
    configs = function(gl, 'glXChooseFBConfig', c.POINTER(ptr), ptr, integer, c.POINTER(integer), c.POINTER(integer))(display, screen, attrs, c.byref(count))
    if not configs or count.value < 1: raise RuntimeError('No GLX pbuffer configuration')
    context = function(gl, 'glXCreateNewContext', ptr, ptr, ptr, integer, ptr, integer)(display, configs[0], 0x8014, None, 1)
    if not context: raise RuntimeError('No software GLX context')
    sizes = (integer * 5)(0x8041, 16, 0x8040, 16, 0)
    buffer = function(gl, 'glXCreatePbuffer', ulong, ptr, ptr, c.POINTER(integer))(display, configs[0], sizes)
    if not function(gl, 'glXMakeContextCurrent', integer, ptr, ulong, ulong, ptr)(display, buffer, buffer, context):
        raise RuntimeError('Cannot bind software GLX context')
    renderer = function(gl, 'glGetString', c.c_char_p, c.c_uint)(0x1F01)
    print('Software OpenGL renderer:', renderer.decode(errors='replace') if renderer else 'unavailable', flush=True)
    if not renderer or b'llvmpipe' not in renderer.lower(): raise RuntimeError('The selected renderer is not llvmpipe')
    function(gl, 'glViewport', None, integer, integer, integer, integer)(0, 0, 16, 16)
    function(gl, 'glClearColor', None, c.c_float, c.c_float, c.c_float, c.c_float)(0, 1, 0, 1)
    function(gl, 'glClear', None, c.c_uint)(0x4000)
    pixels = (c.c_ubyte * (16*16*4))()
    function(gl, 'glReadPixels', None, integer, integer, integer, integer, c.c_uint, c.c_uint, ptr)(0, 0, 16, 16, 0x1908, 0x1401, pixels)
    if function(gl, 'glGetError', c.c_uint)() or bytes(pixels) != bytes([0,255,0,255]) * 256:
        raise RuntimeError('Software OpenGL pixel readback failed')
    function(gl, 'glXMakeContextCurrent', integer, ptr, ulong, ulong, ptr)(display, 0, 0, None)
    function(gl, 'glXDestroyPbuffer', None, ptr, ulong)(display, buffer)
    function(gl, 'glXDestroyContext', None, ptr, ptr)(display, context)
    function(x, 'XFree', integer, ptr)(configs)
    function(x, 'XCloseDisplay', integer, ptr)(display)
    print('PASS: llvmpipe GLX pixel readback')

if __name__ == '__main__':
    try: main()
    except Exception as error: print('Graphics probe unavailable:', error, file=sys.stderr); sys.exit(1)
