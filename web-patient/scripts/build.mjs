/**
 * GlucoPilot 患者端构建脚本
 *
 * 说明：当前 CI/沙箱环境禁止创建子进程管道，Vite 依赖的 esbuild 原生二进制
 * 无法启动（spawn EPERM），标准的 `vite build` 在此环境不可用。
 * 为保证产物仍是 Vite + Rollup 打包，这里采用等价流程：
 *   1. 用 @vue/compiler-sfc 预编译所有 SFC（含 scoped 样式、TypeScript）
 *   2. 用 TypeScript 编译器做 TS → JS（替代 esbuild 的 TS transform）
 *   3. 用 Vite 的 build API + Rollup 打包，关闭 esbuild，使用 terser 压缩
 *
 * 在普通开发机上仍然可以直接使用 vite.config.ts / `vite build` / `vite dev`。
 */
import fs from 'node:fs'
import path from 'node:path'
import crypto from 'node:crypto'
import { fileURLToPath } from 'node:url'
import ts from 'typescript'
import * as sass from 'sass'
import { compileScript, compileStyle, parse } from '@vue/compiler-sfc'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const srcDir = path.join(root, 'src')
const buildDir = path.join(root, '.vite-build')
const outSrcDir = path.join(buildDir, 'src')
const distDir = path.join(root, 'dist')

// ---------------------------------------------------------------------------
// 0. 沙箱兼容：让 Vite 跳过 Windows `net use` 网络盘探测（会 spawn 子进程）
// ---------------------------------------------------------------------------
const nativeRealpath = fs.realpathSync.native
fs.realpathSync.native = function patchedRealpath(target, options) {
  if (path.resolve(String(target)) === root) {
    throw new Error('EISDIR: illegal operation on a directory, read')
  }
  return nativeRealpath.call(fs.realpathSync, target, options)
}

const { build, loadEnv } = await import('vite')

// ---------------------------------------------------------------------------
// 1. 清理并预编译 SFC
// ---------------------------------------------------------------------------
fs.rmSync(buildDir, { recursive: true, force: true })
fs.mkdirSync(outSrcDir, { recursive: true })

const compiledModules = new Map()

function walk(dir) {
  const entries = fs.readdirSync(dir, { withFileTypes: true })
  for (const entry of entries) {
    const full = path.join(dir, entry.name)
    if (entry.isDirectory()) walk(full)
    else if (entry.isFile() && entry.name.endsWith('.vue')) compileSfc(full)
  }
}

function compileSfc(filename) {
  const source = fs.readFileSync(filename, 'utf8')
  const relative = path.relative(srcDir, filename)
  const outputBase = path.join(outSrcDir, relative.replace(/\.vue$/, ''))
  const outputJs = `${outputBase}.mjs`
  const outputCss = `${outputBase}.css`
  const scopeId = `data-v-${crypto
    .createHash('sha256')
    .update(relative)
    .digest('hex')
    .slice(0, 8)}`

  const { descriptor, errors } = parse(source, { filename })
  if (errors.length) {
    throw new Error(`[SFC] ${relative}: ${String(errors[0])}`)
  }
  if (!descriptor.script && !descriptor.scriptSetup) {
    throw new Error(`[SFC] ${relative}: 缺少 <script setup>，无法预编译`)
  }

  const scopedStyle = descriptor.styles.some((style) => style.scoped)
  const compiled = compileScript(descriptor, {
    id: scopeId,
    inlineTemplate: true,
    genDefaultAs: '_sfc_main',
    templateOptions: {
      compilerOptions: {
        expressionPlugins: ['typescript'],
        hoistStatic: true
      }
    }
  })

  let css = ''
  for (const style of descriptor.styles) {
    let content = style.content
    if (style.lang === 'scss') {
      content = sass.compileString(content, {
        loadPaths: [path.dirname(filename), srcDir, root],
        style: 'expanded'
      }).css
    }
    const styleResult = compileStyle({
      source: content,
      filename,
      id: scopeId,
      scoped: style.scoped
    })
    if (styleResult.errors.length) {
      throw new Error(`[SFC style] ${relative}: ${String(styleResult.errors[0])}`)
    }
    css += styleResult.code
  }

  fs.mkdirSync(path.dirname(outputJs), { recursive: true })

  let code = compiled.content
  if (scopedStyle) {
    code += `\n_sfc_main.__scopeId = ${JSON.stringify(scopeId)}`
  }
  code += '\nexport default _sfc_main\n'

  if (css) {
    fs.writeFileSync(outputCss, css)
    code = `import ${JSON.stringify(`./${path.basename(outputCss)}`)}\n${code}`
  }

  const transpiled = ts.transpileModule(code, {
    compilerOptions: {
      target: ts.ScriptTarget.ES2018,
      module: ts.ModuleKind.ESNext,
      moduleResolution: ts.ModuleResolutionKind.Bundler,
      esModuleInterop: true,
      sourceMap: false,
      jsx: ts.JsxEmit.Preserve
    },
    fileName: `${relative}.ts`
  }).outputText

  fs.writeFileSync(outputJs, transpiled)
  compiledModules.set(path.resolve(filename), outputJs)
}

walk(srcDir)

// ---------------------------------------------------------------------------
// 2. Vite 插件：.vue → 预编译产物、env 常量替换、TS 转译
// ---------------------------------------------------------------------------
const vueResolver = {
  name: 'gp:vue-resolver',
  enforce: 'pre',
  resolveId(source, importer) {
    if (!source.split('?')[0].endsWith('.vue')) return null

    let target
    if (source.startsWith('@/')) {
      target = path.resolve(srcDir, source.slice(2))
    } else if (source.startsWith('/src/')) {
      target = path.resolve(root, source.slice(1))
    } else if (path.isAbsolute(source)) {
      target = path.resolve(source)
    } else if (source.startsWith('.')) {
      if (!importer) return null
      const importerPath = path.resolve(importer)
      if (importerPath.startsWith(outSrcDir)) {
        const temporary = path.resolve(path.dirname(importerPath), source)
        target = path.resolve(srcDir, path.relative(outSrcDir, temporary))
      } else {
        target = path.resolve(path.dirname(importerPath), source)
      }
    } else {
      return null
    }

    return compiledModules.get(path.resolve(target)) ?? null
  }
}

const env = loadEnv('production', root, 'VITE_')
const envObject = {
  MODE: 'production',
  BASE_URL: '/',
  PROD: true,
  DEV: false,
  SSR: false,
  ...env
}
const envKeys = Object.keys(envObject).sort((a, b) => b.length - a.length)

const defineEnv = {
  name: 'gp:define-env',
  enforce: 'pre',
  transform(code, id) {
    const clean = id.split('?')[0]
    if (!/\.(m?[jt]sx?|vue|mjs|cjs)$/.test(clean)) return null
    if (id.includes('type=style') || clean.endsWith('.css')) return null
    if (!/process\.env|import\.meta\.env|__VUE_/.test(code)) return null

    let out = code
    out = out.replace(/__VUE_OPTIONS_API__/g, 'true')
    out = out.replace(/__VUE_PROD_DEVTOOLS__/g, 'false')
    out = out.replace(/__VUE_PROD_HYDRATION_MISMATCH_DETAILS__/g, 'false')
    out = out.replace(/process\.env\.NODE_ENV/g, '"production"')
    out = out.replace(/process\.env\.[A-Za-z0-9_]+/g, 'undefined')
    out = out.replace(/process\.env/g, '({})')

    for (const key of envKeys) {
      out = out.split(`import.meta.env.${key}`).join(JSON.stringify(envObject[key]))
    }
    out = out.replace(/import\.meta\.env\.[A-Za-z0-9_]+/g, 'undefined')
    out = out.replace(/import\.meta\.env/g, JSON.stringify(envObject))
    out = out.replace(/import\.meta\.hot/g, 'undefined')
    return { code: out, map: null }
  }
}

const stripTypes = {
  name: 'gp:strip-types',
  enforce: 'post',
  transform(code, id) {
    const clean = id.split('?')[0]
    const cleanPath = path.resolve(clean)
    if (!cleanPath.startsWith(srcDir)) return null
    if (!cleanPath.endsWith('.ts') || cleanPath.endsWith('.d.ts')) return null
    const result = ts.transpileModule(code, {
      compilerOptions: {
        target: ts.ScriptTarget.ES2018,
        module: ts.ModuleKind.ESNext,
        moduleResolution: ts.ModuleResolutionKind.Bundler,
        esModuleInterop: true,
        sourceMap: false,
        jsx: ts.JsxEmit.Preserve
      },
      fileName: cleanPath
    })
    return { code: result.outputText, map: null }
  }
}

// ---------------------------------------------------------------------------
// 3. 打包
// ---------------------------------------------------------------------------
await build({
  configFile: false,
  root,
  publicDir: path.join(root, 'public'),
  plugins: [vueResolver, defineEnv, stripTypes],
  resolve: {
    alias: {
      '@': srcDir
    }
  },
  css: {
    preprocessorOptions: {
      scss: {
        api: 'modern-compiler'
      }
    }
  },
  esbuild: false,
  logLevel: 'info',
  build: {
    outDir: distDir,
    emptyOutDir: true,
    target: 'es2018',
    cssCodeSplit: true,
    cssMinify: false,
    minify: 'terser',
    terserOptions: {
      compress: {
        drop_console: true,
        drop_debugger: true
      },
      format: {
        comments: false
      }
    },
    chunkSizeWarningLimit: 2000,
    rollupOptions: {
      input: path.join(root, 'index.html'),
      output: {
        manualChunks: {
          'vendor-vue': ['vue', 'vue-router', 'pinia'],
          'vendor-vant': ['vant'],
          'vendor-echarts': [
            'echarts/core',
            'echarts/charts',
            'echarts/components',
            'echarts/renderers'
          ]
        }
      }
    }
  }
})

fs.rmSync(buildDir, { recursive: true, force: true })
