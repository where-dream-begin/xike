# 交接：inkwell → React + Vite（TypeScript）

> 给写代码的模型看：照这份把设计稿做成真页面。设计稿就是源码——每屏一个 HTML，样式在 tokens.css 等样式表里；元素上的行内 `style="…"` 多半是用户在工作台里手调的，值以它为准（做成组件时并进组件的样式）。先读源文件（现在的，别照你之前写过的内容），截图只用来对照，别凭截图猜数值。

## 做什么

- 设计目录：`D:\Program Files (x86)\Trae_project\Tomato_clock\design\inkwell`（8 屏，app 390×844）
- 做到：`D:\Program Files (x86)\Trae_project\Tomato_clock\design\inkwell-app`（新建项目：`npm create vite@latest inkwell-app -- --template react-ts`，在 `D:\Program Files (x86)\Trae_project\Tomato_clock\design` 里跑）
- 框架：React + Vite（TypeScript）
- 设计系统：墨刻 Inkwell（设计用的是它的 tokens.css / components.css，项目里也照它）
- 生成时间：2026-12-26 14:26（UTC+8）

## 屏幕和路由

| 屏 | 设计文件 | 建议路由 | 截图（handoff/shots/） | 跳到 |
| --- | --- | --- | --- | --- |
| 习刻 × 墨刻 Inkwell · 设计总览 | index.html | `/` | index-1.jpg、index-2.jpg、index-3.jpg | pomodoro、todos、focus、sleep、dashboard、budget、report |
| 番茄钟 · 习刻 | pomodoro.html | `/pomodoro` | pomodoro-1.jpg、pomodoro-2.jpg | todos、sleep、report、dashboard |
| 待办 · 习刻 | todos.html | `/todos` | todos-1.jpg、todos-2.jpg | pomodoro、sleep、dashboard |
| 学习桌面 · 习刻 | focus.html | `/focus` | focus-1.jpg、focus-2.jpg | pomodoro、todos、sleep、dashboard |
| 作息 · 习刻 | sleep.html | `/sleep` | sleep-1.jpg、sleep-2.jpg | pomodoro、todos、dashboard |
| 数据看板 · 习刻 | dashboard.html | `/dashboard` | dashboard-1.jpg、dashboard-2.jpg | report、budget、pomodoro、todos、sleep |
| 预算 · 习刻 | budget.html | `/budget` | budget-1.jpg、budget-2.jpg | pomodoro、todos、sleep、dashboard |
| 学习报告 · 习刻 | report.html | `/report` | report-1.jpg、report-2.jpg | pomodoro、todos、sleep、dashboard |

## 设计变量

`tokens.css` 里 41 个变量（颜色 38 个：`--color-bg: #F5F1E8`、`--color-surface: #FBF8F2`、`--color-surface-2: #ECE6D9`、`--color-text: #1B1915`、`--color-muted: #67604F`、`--color-line: #DCD4C3`、`--color-line-strong: #8F856F`、`--color-rule: #1B1915`、`--color-primary: #1B1915`、`--color-primary-hover: #3A352D` …）。

- 把 tokens.css 原样放进项目的全局样式（如 `src/styles/tokens.css`）并在入口引入；组件样式里一律用 `var(--…)`，别写死色值、字号。
- 别的样式表：`app.css`、`components.css`（公共样式，拆进对应组件或全局样式）

## 几屏共用的部分（做成组件）

- `.btn`：7 屏都有（pomodoro、todos、focus、sleep、dashboard、budget、report）→ `Btn` 组件
- `.phone`：7 屏都有（pomodoro、todos、focus、sleep、dashboard、budget、report）→ `Phone` 组件
- `.screen-body`：7 屏都有（pomodoro、todos、focus、sleep、dashboard、budget、report）→ `ScreenBody` 组件
- `.section-head`：7 屏都有（index、pomodoro、todos、focus、dashboard、budget、report）→ `SectionHead` 组件
- `.tabbar`：7 屏都有（pomodoro、todos、focus、sleep、dashboard、budget、report）→ `Tabbar` 组件
- `.topbar`：6 屏都有（todos、focus、sleep、dashboard、budget、report）→ `Topbar` 组件
- `.notice`：4 屏都有（pomodoro、todos、sleep、budget）→ `Notice` 组件
- `.input-group`：2 屏都有（todos、budget）→ `InputGroup` 组件
- `.masthead`：2 屏都有（index、pomodoro）→ `Masthead` 组件
- `.segmented`：2 屏都有（todos、dashboard）→ `Segmented` 组件
- `.stat`：2 屏都有（pomodoro、sleep）→ `Stat` 组件
- `.tab`：2 屏都有（todos、dashboard）→ `Tab` 组件
- `icons.svg`：2 个图标（<symbol id>）→ 一个 `Icon` 组件按 id 取，或拆成单个 SVG 组件

## 交互和状态

- todos.html：1 个输入控件（做成受控组件、加校验和出错状态）
- budget.html：2 个输入控件（做成受控组件、加校验和出错状态）
- 悬停 / 聚焦 / 按下的样式 40 处：照搬，别丢。
- 有深色样式：项目里也要能切（跟系统，或 `<html data-theme="dark">`）。

## 图片和字体

- 没有单独的图片、字体文件（图形都写在 HTML / SVG 里）。

## 做法和验收

1. 搭骨架：新建项目 `npm create vite@latest inkwell-app -- --template react-ts`，装好依赖和 react-router-dom；把 tokens.css（和公共样式表）搬进去。
2. 一屏一个页面，路由照上面的表；先抽几屏共用的组件，再拼页面。
3. 结构、文案、数字、图标照设计稿的 HTML 搬；class 名可以改成项目的习惯，样式值（间距、字号、颜色、圆角、阴影）一律用设计变量。
4. 每做完一屏：把开发服务器跑起来，调 `compare_design`（screen 填设计文件名，url 填这一屏在开发服务器上的地址），照差异图把不一样的地方改掉，直到差异在 3% 以内，或者剩下的差别说得出理由（比如真实数据、系统字体）。
5. 全部做完：每屏再对一遍；告诉用户做了哪些页面、怎么跑起来（命令和地址）、还有哪里和设计稿不一样。

别做：改设计（配色、文案、布局）、加设计稿里没有的功能、引入新的 UI 组件库（项目已经在用的除外）。
