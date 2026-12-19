# Components

OpenUI/FX renders the 82 components of the OpenUI standard library (openui-lang 1.3.0) and the six components the chat library draws itself. This page lists every prop of every component, the test that checks it, and a picture of the component's example in the light and dark themes.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="media/components-dark.png">
  <source media="(prefers-color-scheme: light)" srcset="media/components-light.png">
  <img alt="Contact sheet of all 82 standard OpenUI components" src="media/components-light.png" width="880">
</picture>

All 82 standard components rendered headlessly in [light](media/components-light.png) and [dark](media/components-dark.png) themes.

## How this page is checked

- `ComponentPropMatrixTest` renders each listed value of each prop from OpenUI source and checks the JavaFX result: text, style classes, chart data, accessible text, and for controls the action, state or form value that a click, edit, selection or toggle produces. Its `render` tests mount every value fresh. Its `update` tests change the value on a mounted view, then change it back, and check that the reconciler kept the same JavaFX node. Nested fields of object props, such as `rows[].left`, have rows of their own.
- `GallerySweepTest` streams the example of every component one character at a time and checks that nothing throws and that each node keeps its JavaFX node once its type is known. It also checks that every focusable control has an accessible name and role, and that every chart and image describes itself to a screen reader.
- `ComponentsDocTest` writes this page from the library schema and the test cases, and fails when the file is out of date. To refresh it, run `./gradlew :openui-fx-components:test --tests '*ComponentsDocTest' -Popenui.updateDocs`.
- `./gradlew :examples:componentGallery` renders the pictures headless into `docs/components/`. The examples live in `examples/src/main/resources/dev/openuifx/examples/gallery.openui` and `chat-gallery.openui`.

In the tables, the test column names the case in `ComponentPropMatrixTest` and how many values it tries. A few props pick a different JavaFX control, for example a row Stack is an `HBox` and a column Stack a `VBox`. Changing those swaps the control, and their children keep their nodes. Props marked as initial values seed a control once, like an HTML default value, and later changes leave what the user chose.

## Content

### Card

Styled container. variant: "card" (default, elevated) | "sunk" (recessed) | "clear" (transparent). Always full width. Accepts all Stack flex params (default: direction "column"). Cards flex to share space in row/wrap layouts.

`Card(children: component[], variant?: "card" | "sunk" | "clear", direction?: "row" | "column", gap?: "none" | "xs" | "s" | "m" | "l" | "xl" | "2xl", align?: "start" | "center" | "end" | "stretch" | "baseline", justify?: "start" | "center" | "end" | "between" | "around" | "evenly", wrap?: boolean)`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/Card-dark.png">
  <img alt="Card, CardHeader example" src="components/Card-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([Card([
  CardHeader("Field survey", "Sheet 3 of 4"),
  TextContent("Last revised on 7 April.")
])])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `children` | `component[]` | ✓ | `Card.children`, 2 values |
| `variant` (optional) | `"card" \| "sunk" \| "clear"` | ✓ | `Card.variant`, 3 values |
| `direction` (optional) | `"row" \| "column"` | ✓ | `Card.direction`, 2 values |
| `gap` (optional) | `"none" \| "xs" \| "s" \| "m" \| "l" \| "xl" \| "2xl"` | ✓ | `Card.gap`, 7 values |
| `align` (optional) | `"start" \| "center" \| "end" \| "stretch" \| "baseline"` | ✓ | `Card.align`, 5 values |
| `justify` (optional) | `"start" \| "center" \| "end" \| "between" \| "around" \| "evenly"` | ✓ | `Card.justify`, 6 values |
| `wrap` (optional) | `boolean` | ✓ | `Card.wrap`, 2 values |

### CardHeader

Header with optional title and subtitle

`CardHeader(title?: string, subtitle?: string)`

Shown in the [Card](#card) example.

| Prop | Type | Supported | Test |
|---|---|---|---|
| `title` (optional) | `string` | ✓ | `CardHeader.title`, 2 values |
| `subtitle` (optional) | `string` | ✓ | `CardHeader.subtitle`, 2 values |

### TextContent

Text block. Supports markdown. Optional size: "small" | "default" | "large" | "small-heavy" | "large-heavy".

`TextContent(text: string, size?: "small" | "default" | "large" | "small-heavy" | "large-heavy")`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/TextContent-dark.png">
  <img alt="TextContent example" src="components/TextContent-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([
  TextContent("Field notes", "large-heavy"),
  TextContent("Next reading at **14:30**."),
  TextContent("Times in UTC", "small")
])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `text` | `string` | ✓ | `TextContent.text`, 3 values |
| `size` (optional) | `"small" \| "default" \| "large" \| "small-heavy" \| "large-heavy"` | ✓ | `TextContent.size`, 5 values |

### MarkDownRenderer

Renders markdown text with optional container variant

`MarkDownRenderer(textMarkdown: string, variant?: "clear" | "card" | "sunk")`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/MarkDownRenderer-dark.png">
  <img alt="MarkDownRenderer example" src="components/MarkDownRenderer-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([MarkDownRenderer(
  "## Equipment\n- **2** levels\n- **3** tripods\n> Keep upright."
)])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `textMarkdown` | `string` | ✓ | `MarkDownRenderer.textMarkdown`, 3 values |
| `variant` (optional) | `"clear" \| "card" \| "sunk"` | ✓ | `MarkDownRenderer.variant`, 3 values |

### Callout

Callout banner. Optional visible is a reactive $boolean — auto-dismisses after 3s by setting $visible to false.

`Callout(variant: "info" | "warning" | "error" | "success" | "neutral", title: string, description: string, visible?: $binding<boolean>)`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/Callout-dark.png">
  <img alt="Callout example" src="components/Callout-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([Callout("warning",
  "Frost expected", "Cover the outdoor probes."
)])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `variant` | `"info" \| "warning" \| "error" \| "success" \| "neutral"` | ✓ | `Callout.variant`, 5 values |
| `title` | `string` | ✓ | `Callout.title`, 2 values |
| `description` | `string` | ✓ | `Callout.description`, 2 values |
| `visible` (optional) | `boolean` | ✓ | `Callout.visible`, 3 values |

### TextCallout

Text callout with variant, title, and description

`TextCallout(variant?: "neutral" | "info" | "warning" | "success" | "danger", title?: string, description?: string)`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/TextCallout-dark.png">
  <img alt="TextCallout example" src="components/TextCallout-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([TextCallout("info",
  "Time zone", "Readings use UTC."
)])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `variant` (optional) | `"neutral" \| "info" \| "warning" \| "success" \| "danger"` | ✓ | `TextCallout.variant`, 5 values |
| `title` (optional) | `string` | ✓ | `TextCallout.title`, 2 values |
| `description` (optional) | `string` | ✓ | `TextCallout.description`, 3 values |

### Image

Image with alt text and optional URL

`Image(alt: string, src?: string)`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/Image-dark.png">
  <img alt="Image example" src="components/Image-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([Image("Contour drawing", "SAMPLE")])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `alt` | `string` | ✓ | `Image.alt`, 2 values |
| `src` (optional) | `string` | ✓ | `Image.src`, 2 values |

### ImageBlock

Image block with loading state

`ImageBlock(src: string, alt?: string)`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/ImageBlock-dark.png">
  <img alt="ImageBlock example" src="components/ImageBlock-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([ImageBlock("SAMPLE", "West ridge")])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `src` | `string` | ✓ | `ImageBlock.src`, 2 values |
| `alt` (optional) | `string` | ✓ | `ImageBlock.alt`, 2 values |

### ImageGallery

Gallery grid of images with modal preview

`ImageGallery(images: {src: string, alt?: string, details?: string}[])`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/ImageGallery-dark.png">
  <img alt="ImageGallery example" src="components/ImageGallery-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([ImageGallery([
  {src: "SAMPLE", alt: "Ridge", details: "10 m intervals"},
  {src: "DETAIL", alt: "Summit", details: "5 m intervals"}
])])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `images` | `object[]` | ✓ | `ImageGallery.images`, 2 values |
| `images[].src` | `string` | ✓ | `ImageGallery.images[].src`, 2 values |
| `images[].alt` (optional) | `string` | ✓ | `ImageGallery.images[].alt`, 2 values |
| `images[].details` (optional) | `string` | ✓ | `ImageGallery.images[].details`, 2 values |

### CodeBlock

Syntax-highlighted code block

`CodeBlock(language: string, codeString: string)`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/CodeBlock-dark.png">
  <img alt="CodeBlock example" src="components/CodeBlock-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([CodeBlock("java",
  "view.push(delta);\nview.finish();"
)])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `language` | `string` | ✓ | `CodeBlock.language`, 2 values |
| `codeString` | `string` | ✓ | `CodeBlock.codeString`, 2 values |

### InlineHeader

Compact section heading with an optional one-line description, for use inside cards.

`InlineHeader(heading: string, description?: string)`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/InlineHeader-dark.png">
  <img alt="InlineHeader example" src="components/InlineHeader-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([InlineHeader(
  "Elevation", "Metres above sea level"
)])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `heading` | `string` | ✓ | `InlineHeader.heading`, 2 values |
| `description` (optional) | `string` | ✓ | `InlineHeader.description`, 2 values |

## Tables

### Table

Data table — column-oriented. Each Col holds its own data array.

`Table(columns: Col[])`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/Table-dark.png">
  <img alt="Table, Col example" src="components/Table-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([Table([
  Col("Station", ["North", "Ridge", "Lake"]),
  Col("Elevation (m)", [420, 780, 310], "number"),
  Col("Wind (km/h)", [12, 28, 7], "number")
])])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `columns` | `Col[]` | ✓ | `Table.columns`, 2 values |

### Col

Column definition — holds label + data array

`Col(label: string, data: any, type?: "string" | "number" | "action")`

Shown in the [Table](#table) example.

| Prop | Type | Supported | Test |
|---|---|---|---|
| `label` | `string` | ✓ | `Col.label`, 2 values |
| `data` | `any` | ✓ | `Col.data`, 3 values |
| `type` (optional) | `"string" \| "number" \| "action"` | ✓ | `Col.type`, 3 values |

### EditableTable

Spreadsheet-like table whose cells the user can edit inline (text, number, url, date, select columns); edits are saved back as a form field

`EditableTable(name?: string, columns?: {type: "text" | "number" | "date-single" | "select" | "url", key?: string, header?: string, width?: number, options?: {value: string, label: string}[]}[], data?: {id: string, values: (string | number)[]}[])`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/EditableTable-dark.png">
  <img alt="EditableTable example" src="components/EditableTable-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([EditableTable("roster", [
  {type: "text", key: "site", header: "Station"},
  {type: "number", key: "n", header: "Crew"}
], [
  {id: "1", values: ["Summit", 3]},
  {id: "2", values: ["Base", 6]}
])])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `name` | `string` | ✓ | `EditableTable.name`, 2 values |
| `columns` | `object[]` | ✓ | `EditableTable.columns`, 2 values |
| `columns[].type` | `"text" \| "number" \| "date-single" \| "select" \| "url"` | ✓ | `EditableTable.columns[].type`, 5 values |
| `columns[].key` | `string` | ✓ | `EditableTable.columns[].key`, 2 values |
| `columns[].header` | `string` | ✓ | `EditableTable.columns[].header`, 2 values |
| `columns[].width` (optional) | `number` | ✓ | `EditableTable.columns[].width`, 2 values |
| `columns[].options` (optional) | `object[]` | ✓ | `EditableTable.columns[].options`, 2 values |
| `columns[].options[].value` | `string` | ✓ | `EditableTable.columns[].options[].value`, 2 values |
| `columns[].options[].label` | `string` | ✓ | `EditableTable.columns[].options[].label`, 2 values |
| `data` | `object[]` | ✓ | `EditableTable.data`, 2 values |
| `data[].id` | `string` | ✓ | `EditableTable.data[].id`, 2 values |
| `data[].values` | `(string \| number)[]` | ✓ | `EditableTable.data[].values`, 2 values |

## Charts (2D)

### BarChart

Vertical bars; use for comparing values across categories with one or more series

`BarChart(labels: string[], series: Series[], variant?: "grouped" | "stacked", xLabel?: string, yLabel?: string, height?: number, stackGroups?: Record<string, string>)`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/BarChart-dark.png">
  <img alt="BarChart, Series example" src="components/BarChart-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([BarChart(
  ["Mon", "Tue", "Wed", "Thu", "Fri"],
  [north, south], "grouped", "", "Rain (mm)"
)])
north = Series("North", [7, 14, 9, 18, 12])
south = Series("South", [5, 11, 8, 12, 6])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `labels` | `string[]` | ✓ | `BarChart.labels`, 2 values |
| `series` | `Series[]` | ✓ | `BarChart.series`, 3 values |
| `variant` (optional) | `"grouped" \| "stacked"` | ✓ | `BarChart.variant`, 2 values |
| `xLabel` (optional) | `string` | ✓ | `BarChart.xLabel`, 2 values |
| `yLabel` (optional) | `string` | ✓ | `BarChart.yLabel`, 2 values |
| `height` (optional) | `number` | ✓ | `BarChart.height`, 2 values |
| `stackGroups` (optional) | `Record<string, string>` | ✓ | `BarChart.stackGroups`, 2 values |

### LineChart

Lines over categories; use for trends and continuous data over time

`LineChart(labels: string[], series: Series[], variant?: "linear" | "natural" | "step", xLabel?: string, yLabel?: string, height?: number)`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/LineChart-dark.png">
  <img alt="LineChart example" src="components/LineChart-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([LineChart(
  ["06", "08", "10", "12", "14", "16", "18"],
  [ridge, lake], "linear", "Hour", "°C"
)])
ridge = Series("Ridge", [5, 7, 11, 14, 12, 10, 6])
lake = Series("Lake", [9, 10, 13, 17, 18, 14, 11])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `labels` | `string[]` | ✓ | `LineChart.labels`, 2 values |
| `series` | `Series[]` | ✓ | `LineChart.series`, 3 values |
| `variant` (optional) | `"linear" \| "natural" \| "step"` | ✓ | `LineChart.variant`, 3 values |
| `xLabel` (optional) | `string` | ✓ | `LineChart.xLabel`, 2 values |
| `yLabel` (optional) | `string` | ✓ | `LineChart.yLabel`, 2 values |
| `height` (optional) | `number` | ✓ | `LineChart.height`, 2 values |

### AreaChart

Filled area under lines; use for cumulative totals or volume trends over time

`AreaChart(labels: string[], series: Series[], variant?: "linear" | "natural" | "step", xLabel?: string, yLabel?: string, height?: number)`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/AreaChart-dark.png">
  <img alt="AreaChart example" src="components/AreaChart-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([AreaChart(
  ["06", "08", "10", "12", "14", "16"],
  [Series("Flow", [2, 5, 11, 8, 6, 4])],
  "linear", "Hour", "m³/s"
)])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `labels` | `string[]` | ✓ | `AreaChart.labels`, 2 values |
| `series` | `Series[]` | ✓ | `AreaChart.series`, 3 values |
| `variant` (optional) | `"linear" \| "natural" \| "step"` | ✓ | `AreaChart.variant`, 3 values |
| `xLabel` (optional) | `string` | ✓ | `AreaChart.xLabel`, 2 values |
| `yLabel` (optional) | `string` | ✓ | `AreaChart.yLabel`, 2 values |
| `height` (optional) | `number` | ✓ | `AreaChart.height`, 2 values |

### RadarChart

Spider/web chart; use for comparing multiple variables across one or more entities

`RadarChart(labels: string[], series: Series[])`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/RadarChart-dark.png">
  <img alt="RadarChart example" src="components/RadarChart-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([RadarChart(
  ["Speed", "Range", "Grip", "Comfort", "Storage"],
  [Series("Trail", [6, 9, 10, 7, 8]),
   Series("Road", [10, 7, 6, 8, 5])]
)])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `labels` | `string[]` | ✓ | `RadarChart.labels`, 2 values |
| `series` | `Series[]` | ✓ | `RadarChart.series`, 3 values |

### HorizontalBarChart

Horizontal bars; prefer when category labels are long or for ranked lists

`HorizontalBarChart(labels: string[], series: Series[], variant?: "grouped" | "stacked", xLabel?: string, yLabel?: string)`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/HorizontalBarChart-dark.png">
  <img alt="HorizontalBarChart example" src="components/HorizontalBarChart-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([HorizontalBarChart(
  ["Lake", "Ridge", "Forest"],
  [Series("Distance", [11, 8, 4])],
  "grouped", "km"
)])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `labels` | `string[]` | ✓ | `HorizontalBarChart.labels`, 2 values |
| `series` | `Series[]` | ✓ | `HorizontalBarChart.series`, 3 values |
| `variant` (optional) | `"grouped" \| "stacked"` | ✓ | `HorizontalBarChart.variant`, 2 values |
| `xLabel` (optional) | `string` | ✓ | `HorizontalBarChart.xLabel`, 2 values |
| `yLabel` (optional) | `string` | ✓ | `HorizontalBarChart.yLabel`, 2 values |

### Series

One data series; use null for a missing value

`Series(category: string, values: number[])`

Shown in the [BarChart](#barchart) example.

| Prop | Type | Supported | Test |
|---|---|---|---|
| `category` | `string` | ✓ | `Series.category`, 2 values |
| `values` | `(number \| null)[]` | ✓ | `Series.values`, 3 values |

## Charts (1D)

### PieChart

Circular slices; use plucked arrays: PieChart(data.categories, data.values)

`PieChart(labels: string[], values: number[], variant?: "pie" | "donut", appearance?: "circular" | "semiCircular")`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/PieChart-dark.png">
  <img alt="PieChart example" src="components/PieChart-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([PieChart(
  ["Forest", "Meadow", "Water"],
  [52, 31, 17], "donut"
)])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `labels` | `string[]` | ✓ | `PieChart.labels`, 2 values |
| `values` | `number[]` | ✓ | `PieChart.values`, 3 values |
| `variant` (optional) | `"pie" \| "donut"` | ✓ | `PieChart.variant`, 2 values |
| `appearance` (optional) | `"circular" \| "semiCircular"` | ✓ | `PieChart.appearance`, 2 values |

### RadialChart

Radial bars; use plucked arrays: RadialChart(data.categories, data.values)

`RadialChart(labels: string[], values: number[])`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/RadialChart-dark.png">
  <img alt="RadialChart example" src="components/RadialChart-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([RadialChart(
  ["North", "South", "West"], [90, 62, 48]
)])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `labels` | `string[]` | ✓ | `RadialChart.labels`, 2 values |
| `values` | `number[]` | ✓ | `RadialChart.values`, 3 values |

### SingleStackedBarChart

Single horizontal stacked bar; use plucked arrays: SingleStackedBarChart(data.categories, data.values)

`SingleStackedBarChart(labels: string[], values: number[])`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/SingleStackedBarChart-dark.png">
  <img alt="SingleStackedBarChart example" src="components/SingleStackedBarChart-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([SingleStackedBarChart(
  ["Rail", "Road", "Foot"], [38, 17, 6]
)])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `labels` | `string[]` | ✓ | `SingleStackedBarChart.labels`, 2 values |
| `values` | `number[]` | ✓ | `SingleStackedBarChart.values`, 2 values |

### Slice

One slice with label and numeric value

`Slice(category: string, value: number)`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/Slice-dark.png">
  <img alt="Slice example" src="components/Slice-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([
  Slice("Land", 71), Slice("Water", 29),
  TextContent("Slice is a hidden data marker. PieChart takes parallel arrays."),
  PieChart(["Land", "Water"], [71, 29])
])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `category` | `string` | ✓, renders nothing, as upstream | `Slice.category`, 2 values |
| `value` | `number` | ✓, renders nothing, as upstream | `Slice.value`, 2 values |

## Charts (scatter)

### ScatterChart

X/Y scatter plot; use for correlations, distributions, and clustering

`ScatterChart(datasets: ScatterSeries[], xLabel?: string, yLabel?: string)`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/ScatterChart-dark.png">
  <img alt="ScatterChart, ScatterSeries, Point example" src="components/ScatterChart-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([ScatterChart([series],
  "Elevation (m)", "Temperature (°C)"
)])
series = ScatterSeries("Noon", [
  Point(100, 19), Point(260, 18),
  Point(310, 15), Point(570, 14),
  Point(660, 10), Point(830, 9)
])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `datasets` | `ScatterSeries[]` | ✓ | `ScatterChart.datasets`, 3 values |
| `xLabel` (optional) | `string` | ✓ | `ScatterChart.xLabel`, 2 values |
| `yLabel` (optional) | `string` | ✓ | `ScatterChart.yLabel`, 2 values |

### ScatterSeries

Named dataset

`ScatterSeries(name: string, points: Point[])`

Shown in the [ScatterChart](#scatterchart) example.

| Prop | Type | Supported | Test |
|---|---|---|---|
| `name` | `string` | ✓ | `ScatterSeries.name`, 2 values |
| `points` | `Point[]` | ✓ | `ScatterSeries.points`, 2 values |

### Point

Data point with numeric coordinates

`Point(x: number, y: number, z?: number)`

Shown in the [ScatterChart](#scatterchart) example.

| Prop | Type | Supported | Test |
|---|---|---|---|
| `x` | `number` | ✓ | `Point.x`, 2 values |
| `y` | `number` | ✓ | `Point.y`, 2 values |
| `z` (optional) | `number` | ✓ | `Point.z`, 2 values |

## Forms

### Form

Form container with fields and explicit action buttons

`Form(name: string, buttons: Buttons, fields?: FormControl[])`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/Form-dark.png">
  <img alt="Form, FormControl example" src="components/Form-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([Form("report", send, [
  FormControl("Station", Input("name",
    "Station name", "text", {required: true}))
])])
send = Buttons([Button("Submit",
  @ToAssistant("Report received"))])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `name` | `string` | ✓ | `Form.name`, 2 values |
| `buttons` | `Buttons` | ✓ | `Form.buttons`, 2 values |
| `fields` | `FormControl[]` | ✓ | `Form.fields`, 2 values |

### FormControl

Field with label, input component, and optional hint text

`FormControl(label: string, input: Input | TextArea | Select | DatePicker | Slider | CheckBoxGroup | RadioGroup | Chips | OptionCards, hint?: string)`

Shown in the [Form](#form) example.

| Prop | Type | Supported | Test |
|---|---|---|---|
| `label` | `string` | ✓ | `FormControl.label`, 2 values |
| `input` | `component` | ✓ | `FormControl.input`, 3 values |
| `hint` (optional) | `string` | ✓ | `FormControl.hint`, 2 values |

### Label

Text label

`Label(text: string)`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/Label-dark.png">
  <img alt="Label, Input example" src="components/Label-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([Label("Station"),
  Input("station", "Station name", "text")
])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `text` | `string` | ✓ | `Label.text`, 2 values |

### Input

`Input(name: string, placeholder?: string, type?: "text" | "email" | "password" | "number" | "url", rules?: {required?: boolean, email?: boolean, url?: boolean, numeric?: boolean, min?: number, max?: number, minLength?: number, maxLength?: number, pattern?: string}, value?: $binding<string>)`

Shown in the [Label](#label) example.

| Prop | Type | Supported | Test |
|---|---|---|---|
| `name` | `string` | ✓ | `Input.name`, 2 values |
| `placeholder` (optional) | `string` | ✓ | `Input.placeholder`, 2 values |
| `type` (optional) | `"text" \| "email" \| "password" \| "number" \| "url"` | ✓, swaps the control | `Input.type`, 5 values |
| `rules` (optional) | `object` | ✓ | `Input.rules`, 11 values |
| `value` (optional) | `string` | ✓ | `Input.value`, 2 values |

### TextArea

`TextArea(name: string, placeholder?: string, rows?: number, rules?: {required?: boolean, email?: boolean, url?: boolean, numeric?: boolean, min?: number, max?: number, minLength?: number, maxLength?: number, pattern?: string}, value?: $binding<string>)`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/TextArea-dark.png">
  <img alt="TextArea example" src="components/TextArea-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([TextArea("notes",
  "Add observations…", 4
)])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `name` | `string` | ✓ | `TextArea.name`, 2 values |
| `placeholder` (optional) | `string` | ✓ | `TextArea.placeholder`, 2 values |
| `rows` (optional) | `number` | ✓ | `TextArea.rows`, 3 values |
| `rules` (optional) | `object` | ✓ | `TextArea.rules`, 3 values |
| `value` (optional) | `string` | ✓ | `TextArea.value`, 2 values |

### Select

`Select(name: string, items: SelectItem[], placeholder?: string, rules?: {required?: boolean, email?: boolean, url?: boolean, numeric?: boolean, min?: number, max?: number, minLength?: number, maxLength?: number, pattern?: string}, value?: $binding<string>, size?: "small" | "medium" | "large")`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/Select-dark.png">
  <img alt="Select, SelectItem example" src="components/Select-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([Select("station", [
  SelectItem("a", "North bank"),
  SelectItem("b", "West ridge")
], "Choose a station")])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `name` | `string` | ✓ | `Select.name`, 2 values |
| `items` | `SelectItem[]` | ✓ | `Select.items`, 2 values |
| `placeholder` (optional) | `string` | ✓ | `Select.placeholder`, 2 values |
| `rules` (optional) | `object` | ✓ | `Select.rules`, 2 values |
| `value` (optional) | `string` | ✓ | `Select.value`, 2 values |
| `size` (optional) | `"small" \| "medium" \| "large"` | ✓ | `Select.size`, 3 values |

### SelectItem

Option for Select

`SelectItem(value: string, label: string)`

Shown in the [Select](#select) example.

| Prop | Type | Supported | Test |
|---|---|---|---|
| `value` | `string` | ✓ | `SelectItem.value`, 2 values |
| `label` | `string` | ✓ | `SelectItem.label`, 2 values |

### DatePicker

`DatePicker(name: string, mode?: "single" | "range", rules?: {required?: boolean, email?: boolean, url?: boolean, numeric?: boolean, min?: number, max?: number, minLength?: number, maxLength?: number, pattern?: string}, value?: $binding<any>)`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/DatePicker-dark.png">
  <img alt="DatePicker example" src="components/DatePicker-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([DatePicker("survey", "range")])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `name` | `string` | ✓ | `DatePicker.name`, 2 values |
| `mode` (optional) | `"single" \| "range"` | ✓ | `DatePicker.mode`, 2 values |
| `rules` (optional) | `object` | ✓ | `DatePicker.rules`, 2 values |
| `value` (optional) | `any` | ✓ | `DatePicker.value`, 2 values |

### Slider

Numeric slider input; supports continuous and discrete (stepped) variants

`Slider(name: string, variant: "continuous" | "discrete", min: number, max: number, step?: number, defaultValue?: number[], label?: string, rules?: {required?: boolean, email?: boolean, url?: boolean, numeric?: boolean, min?: number, max?: number, minLength?: number, maxLength?: number, pattern?: string}, value?: $binding<number[]>)`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/Slider-dark.png">
  <img alt="Slider example" src="components/Slider-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([Slider("minutes",
  "discrete", 5, 60, 5, [20], "Interval (min)"
)])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `name` | `string` | ✓ | `Slider.name`, 2 values |
| `variant` | `"continuous" \| "discrete"` | ✓ | `Slider.variant`, 2 values |
| `min` | `number` | ✓ | `Slider.min`, 2 values |
| `max` | `number` | ✓ | `Slider.max`, 2 values |
| `step` (optional) | `number` | ✓ | `Slider.step`, 3 values |
| `defaultValue` (optional) | `number[]` | ✓ | `Slider.defaultValue`, 2 values |
| `label` (optional) | `string` | ✓ | `Slider.label`, 2 values |
| `rules` (optional) | `object` | ✓ | `Slider.rules`, 2 values |
| `value` (optional) | `number[]` | ✓ | `Slider.value`, 2 values |

### CheckBoxGroup

`CheckBoxGroup(name: string, items: CheckBoxItem[], rules?: {required?: boolean, email?: boolean, url?: boolean, numeric?: boolean, min?: number, max?: number, minLength?: number, maxLength?: number, pattern?: string}, value?: $binding<Record<string, boolean>>)`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/CheckBoxGroup-dark.png">
  <img alt="CheckBoxGroup, CheckBoxItem example" src="components/CheckBoxGroup-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([CheckBoxGroup("kit", [
  CheckBoxItem("Compass", "Brass", "c", true),
  CheckBoxItem("Map", "Waterproof", "m", false)
])])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `name` | `string` | ✓ | `CheckBoxGroup.name`, 2 values |
| `items` | `CheckBoxItem[]` | ✓ | `CheckBoxGroup.items`, 2 values |
| `rules` (optional) | `object` | ✓ | `CheckBoxGroup.rules`, 2 values |
| `value` (optional) | `Record<string, boolean>` | ✓ | `CheckBoxGroup.value`, 2 values |

### CheckBoxItem

`CheckBoxItem(label: string, description: string, name: string, defaultChecked?: boolean)`

Shown in the [CheckBoxGroup](#checkboxgroup) example.

| Prop | Type | Supported | Test |
|---|---|---|---|
| `label` | `string` | ✓ | `CheckBoxItem.label`, 2 values |
| `description` | `string` | ✓ | `CheckBoxItem.description`, 2 values |
| `name` | `string` | ✓ | `CheckBoxItem.name`, 2 values |
| `defaultChecked` (optional) | `boolean` | ✓ | `CheckBoxItem.defaultChecked`, 2 values |

### RadioGroup

`RadioGroup(name: string, items: RadioItem[], defaultValue?: string, rules?: {required?: boolean, email?: boolean, url?: boolean, numeric?: boolean, min?: number, max?: number, minLength?: number, maxLength?: number, pattern?: string}, value?: $binding<string>)`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/RadioGroup-dark.png">
  <img alt="RadioGroup, RadioItem example" src="components/RadioGroup-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([RadioGroup("units", [
  RadioItem("Metric", "Metres", "m"),
  RadioItem("Imperial", "Feet", "ft")
], "m")])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `name` | `string` | ✓ | `RadioGroup.name`, 2 values |
| `items` | `RadioItem[]` | ✓ | `RadioGroup.items`, 2 values |
| `defaultValue` (optional) | `string` | ✓ | `RadioGroup.defaultValue`, 3 values |
| `rules` (optional) | `object` | ✓ | `RadioGroup.rules`, 2 values |
| `value` (optional) | `string` | ✓ | `RadioGroup.value`, 2 values |

### RadioItem

`RadioItem(label: string, description: string, value: string)`

Shown in the [RadioGroup](#radiogroup) example.

| Prop | Type | Supported | Test |
|---|---|---|---|
| `label` | `string` | ✓ | `RadioItem.label`, 2 values |
| `description` | `string` | ✓ | `RadioItem.description`, 2 values |
| `value` | `string` | ✓ | `RadioItem.value`, 2 values |

### SwitchGroup

Group of switch toggles

`SwitchGroup(name: string, items: SwitchItem[], variant?: "clear" | "card" | "sunk", value?: $binding<Record<string, boolean>>)`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/SwitchGroup-dark.png">
  <img alt="SwitchGroup, SwitchItem example" src="components/SwitchGroup-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([SwitchGroup("log", [
  SwitchItem("Record GPS", "Every minute", "gps", true),
  SwitchItem("Sync", "When online", "sync", false)
])])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `name` | `string` | ✓ | `SwitchGroup.name`, 2 values |
| `items` | `SwitchItem[]` | ✓ | `SwitchGroup.items`, 2 values |
| `variant` (optional) | `"clear" \| "card" \| "sunk"` | ✓ | `SwitchGroup.variant`, 3 values |
| `value` (optional) | `Record<string, boolean>` | ✓ | `SwitchGroup.value`, 2 values |

### SwitchItem

Individual switch toggle

`SwitchItem(label?: string, description?: string, name: string, defaultChecked?: boolean)`

Shown in the [SwitchGroup](#switchgroup) example.

| Prop | Type | Supported | Test |
|---|---|---|---|
| `label` (optional) | `string` | ✓ | `SwitchItem.label`, 2 values |
| `description` (optional) | `string` | ✓ | `SwitchItem.description`, 2 values |
| `name` | `string` | ✓ | `SwitchItem.name`, 2 values |
| `defaultChecked` (optional) | `boolean` | ✓ | `SwitchItem.defaultChecked`, 2 values |

### ChipItem

A single selectable chip inside a Chips group, with a value, label and optional icon.

`ChipItem(value: string, label: string, icon?: Icon, disabled?: boolean)`

Shown in the [Chips](#chips) example.

| Prop | Type | Supported | Test |
|---|---|---|---|
| `value` | `string` | ✓ | `ChipItem.value`, 2 values |
| `label` | `string` | ✓ | `ChipItem.label`, 2 values |
| `icon` (optional) | `Icon` | ✓ | `ChipItem.icon`, 2 values |
| `disabled` (optional) | `boolean` | ✓ | `ChipItem.disabled`, 2 values |

### Chips

A form field of compact selectable chips for choosing one or many short options; the selection is stored under `name`.

`Chips(name: string, type?: "single" | "multiple", items?: ChipItem[], rules?: {required?: boolean, email?: boolean, url?: boolean, numeric?: boolean, min?: number, max?: number, minLength?: number, maxLength?: number, pattern?: string}, defaultValue?: string | string[])`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/Chips-dark.png">
  <img alt="Chips, ChipItem example" src="components/Chips-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([Chips("sky", "multiple", [
  ChipItem("fog", "Fog"),
  ChipItem("rain", "Rain"),
  ChipItem("snow", "Snow")
], null, ["fog"])])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `name` | `string` | ✓ | `Chips.name`, 2 values |
| `type` | `"single" \| "multiple"` | ✓ | `Chips.type`, 2 values |
| `items` | `ChipItem[]` | ✓ | `Chips.items`, 2 values |
| `rules` (optional) | `object` | ✓ | `Chips.rules`, 2 values |
| `defaultValue` (optional) | `string \| string[]` | ✓, initial value | `Chips.defaultValue`, 3 values |

### OptionCard

A single selectable card inside an OptionCards group, with a value, title, optional subtitle and an optional Icon or Image on top.

`OptionCard(value: string, title: string, subtitle?: string, topContent?: Icon | Image, disabled?: boolean)`

Shown in the [OptionCards](#optioncards) example.

| Prop | Type | Supported | Test |
|---|---|---|---|
| `value` | `string` | ✓ | `OptionCard.value`, 2 values |
| `title` | `string` | ✓ | `OptionCard.title`, 2 values |
| `subtitle` (optional) | `string` | ✓ | `OptionCard.subtitle`, 2 values |
| `topContent` (optional) | `Icon \| Image` | ✓ | `OptionCard.topContent`, 3 values |
| `disabled` (optional) | `boolean` | ✓ | `OptionCard.disabled`, 2 values |

### OptionCards

A form field of selectable cards (title, optional subtitle, optional icon or image) laid out in a responsive grid for choosing one or many options; the selection is stored under `name`.

`OptionCards(name: string, type?: "single" | "multiple", items?: OptionCard[], rules?: {required?: boolean, email?: boolean, url?: boolean, numeric?: boolean, min?: number, max?: number, minLength?: number, maxLength?: number, pattern?: string}, defaultValue?: string | string[])`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/OptionCards-dark.png">
  <img alt="OptionCards, OptionCard example" src="components/OptionCards-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([OptionCards("route", "single", [
  OptionCard("east", "East pass", "8 km"),
  OptionCard("west", "River trail", "11 km")
], null, "east")])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `name` | `string` | ✓ | `OptionCards.name`, 2 values |
| `type` | `"single" \| "multiple"` | ✓ | `OptionCards.type`, 2 values |
| `items` | `OptionCard[]` | ✓ | `OptionCards.items`, 2 values |
| `rules` (optional) | `object` | ✓ | `OptionCards.rules`, 2 values |
| `defaultValue` (optional) | `string \| string[]` | ✓, initial value | `OptionCards.defaultValue`, 2 values |

## Buttons

### Button

Clickable button

`Button(label: string, action?: ActionExpression, variant?: "primary" | "secondary" | "tertiary", type?: "normal" | "destructive", size?: "extra-small" | "small" | "medium" | "large")`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/Button-dark.png">
  <img alt="Button, Buttons example" src="components/Button-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([Buttons([
  Button("Save", @ToAssistant("Save entry")),
  Button("Cancel", @ToAssistant("Cancel entry"),
    "secondary")
])])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `label` | `string` | ✓ | `Button.label`, 2 values |
| `action` (optional) | `ActionExpression` | ✓ | `Button.action`, 4 values |
| `variant` (optional) | `"primary" \| "secondary" \| "tertiary"` | ✓ | `Button.variant`, 3 values |
| `type` (optional) | `"normal" \| "destructive"` | ✓ | `Button.type`, 2 values |
| `size` (optional) | `"extra-small" \| "small" \| "medium" \| "large"` | ✓ | `Button.size`, 4 values |

### Buttons

Group of Button components. direction: "row" (default) | "column".

`Buttons(buttons: Button[], direction?: "row" | "column")`

Shown in the [Button](#button) example.

| Prop | Type | Supported | Test |
|---|---|---|---|
| `buttons` | `Button[]` | ✓ | `Buttons.buttons`, 2 values |
| `direction` (optional) | `"row" \| "column"` | ✓, swaps the control | `Buttons.direction`, 2 values |

### IconButton

Icon-only button. name is the accessible label and the action label; icon is an Icon; action fires on click.

`IconButton(name: string, icon: Icon, action?: ActionExpression, variant?: "primary" | "secondary" | "tertiary", size?: "extra-small" | "small" | "medium" | "large", shape?: "square" | "circle")`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/IconButton-dark.png">
  <img alt="IconButton, Icon example" src="components/IconButton-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([IconButton("Refresh",
  Icon("refresh-cw"), @ToAssistant("Refresh")
)])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `name` | `string` | ✓ | `IconButton.name`, 2 values |
| `icon` | `Icon` | ✓ | `IconButton.icon`, 2 values |
| `action` (optional) | `ActionExpression` | ✓ | `IconButton.action`, 3 values |
| `variant` (optional) | `"primary" \| "secondary" \| "tertiary"` | ✓ | `IconButton.variant`, 3 values |
| `size` (optional) | `"extra-small" \| "small" \| "medium" \| "large"` | ✓ | `IconButton.size`, 4 values |
| `shape` (optional) | `"square" \| "circle"` | ✓ | `IconButton.shape`, 2 values |

## Layout

### Stack

Flex container. direction: "row"|"column" (default "column"). gap: "none"|"xs"|"s"|"m"|"l"|"xl"|"2xl" (default "m"). align: "start"|"center"|"end"|"stretch"|"baseline". justify: "start"|"center"|"end"|"between"|"around"|"evenly".

`Stack(children: any[], direction?: "row" | "column", gap?: "none" | "xs" | "s" | "m" | "l" | "xl" | "2xl", align?: "start" | "center" | "end" | "stretch" | "baseline", justify?: "start" | "center" | "end" | "between" | "around" | "evenly", wrap?: boolean)`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/Stack-dark.png">
  <img alt="Stack, Separator example" src="components/Stack-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([
  TextContent("08:45   Depart"),
  Separator("vertical"),
  TextContent("10:15   Arrive")
], "row", "m", "center")
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `children` | `any[]` | ✓ | `Stack.children`, 2 values |
| `direction` (optional) | `"row" \| "column"` | ✓, swaps the control | `Stack.direction`, 2 values |
| `gap` (optional) | `"none" \| "xs" \| "s" \| "m" \| "l" \| "xl" \| "2xl"` | ✓ | `Stack.gap`, 7 values |
| `align` (optional) | `"start" \| "center" \| "end" \| "stretch" \| "baseline"` | ✓ | `Stack.align`, 5 values |
| `justify` (optional) | `"start" \| "center" \| "end" \| "between" \| "around" \| "evenly"` | ✓ | `Stack.justify`, 6 values |
| `wrap` (optional) | `boolean` | ✓, swaps the control | `Stack.wrap`, 2 values |

### Tabs

Tabbed container

`Tabs(items: TabItem[])`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/Tabs-dark.png">
  <img alt="Tabs, TabItem example" src="components/Tabs-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([Tabs([one, two])])
one = TabItem("a", "Outbound", [
  TextContent("08:45   Kyoto → Osaka")
])
two = TabItem("b", "Return", [
  TextContent("17:10   Osaka → Kyoto")
])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `items` | `TabItem[]` | ✓ | `Tabs.items`, 2 values |

### TabItem

value is unique id, trigger is tab label, content is array of components

`TabItem(value: string, trigger: string, content: component[])`

Shown in the [Tabs](#tabs) example.

| Prop | Type | Supported | Test |
|---|---|---|---|
| `value` | `string` | ✓ | `TabItem.value`, 2 values |
| `trigger` | `string` | ✓ | `TabItem.trigger`, 2 values |
| `content` | `component[]` | ✓ | `TabItem.content`, 2 values |

### Accordion

Collapsible sections

`Accordion(items: AccordionItem[])`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/Accordion-dark.png">
  <img alt="Accordion, AccordionItem example" src="components/Accordion-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([Accordion([
  AccordionItem("cycles", "Bicycles", [
    TextContent("Fold bikes before boarding.")
  ]),
  AccordionItem("bags", "Luggage", [
    TextContent("Use the overhead racks.")
  ])
])])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `items` | `AccordionItem[]` | ✓ | `Accordion.items`, 2 values |

### AccordionItem

value is unique id, trigger is section title

`AccordionItem(value: string, trigger: string, content: component[])`

Shown in the [Accordion](#accordion) example.

| Prop | Type | Supported | Test |
|---|---|---|---|
| `value` | `string` | ✓ | `AccordionItem.value`, 2 values |
| `trigger` | `string` | ✓ | `AccordionItem.trigger`, 2 values |
| `content` | `component[]` | ✓ | `AccordionItem.content`, 2 values |

### Steps

Step-by-step guide

`Steps(items: StepsItem[])`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/Steps-dark.png">
  <img alt="Steps, StepsItem example" src="components/Steps-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([Steps([
  StepsItem("08:00", "Check in at reception."),
  StepsItem("08:30", "Meet in the workshop."),
  StepsItem("09:00", "Begin the field survey.")
])])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `items` | `StepsItem[]` | ✓ | `Steps.items`, 2 values |

### StepsItem

title and details text for one step

`StepsItem(title: string, details: string)`

Shown in the [Steps](#steps) example.

| Prop | Type | Supported | Test |
|---|---|---|---|
| `title` | `string` | ✓ | `StepsItem.title`, 2 values |
| `details` | `string` | ✓ | `StepsItem.details`, 2 values |

### Carousel

Horizontal scrollable carousel

`Carousel(children: component[][], variant?: "card" | "sunk")`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/Carousel-dark.png">
  <img alt="Carousel example" src="components/Carousel-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([Carousel([
  [TextContent("01   North platform")],
  [TextContent("02   River crossing")],
  [TextContent("03   South platform")]
])])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `children` | `component[][]` | ✓ | `Carousel.children`, 2 values |
| `variant` (optional) | `"card" \| "sunk"` | ✓ | `Carousel.variant`, 2 values |

### Separator

Visual divider between content sections

`Separator(orientation?: "horizontal" | "vertical", decorative?: boolean)`

Shown in the [Stack](#stack) example.

| Prop | Type | Supported | Test |
|---|---|---|---|
| `orientation` (optional) | `"horizontal" \| "vertical"` | ✓ | `Separator.orientation`, 2 values |
| `decorative` (optional) | `boolean` | ✓ | `Separator.decorative`, 2 values |

### Modal

Modal dialog. open is a reactive $boolean binding — set to true to open, X/Escape/backdrop auto-closes. Put Form with buttons inside children.

`Modal(title: string, open?: $binding<boolean>, children: component[], size?: "sm" | "md" | "lg")`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/Modal-dark.png">
  <img alt="Modal example" src="components/Modal-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
$open = false
root = Stack([launch, dialog])
launch = Button("View manifest",
  Action([@Set($open, true)]))
dialog = Modal("Manifest", $open, [
  TextContent("Four crates · 86 kg")
])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `title` | `string` | ✓ | `Modal.title`, 2 values |
| `open` (optional) | `boolean` | ✓ | `Modal.open`, 2 values |
| `children` | `component[]` | ✓ | `Modal.children`, 2 values |
| `size` (optional) | `"sm" \| "md" \| "lg"` | ✓ | `Modal.size`, 3 values |

## Data display

### TagBlock

tags is an array of strings; optional size sm | md | lg

`TagBlock(tags: string[], size?: "sm" | "md" | "lg")`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/TagBlock-dark.png">
  <img alt="TagBlock example" src="components/TagBlock-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([TagBlock(
  ["Alpine", "Gravel", "Loop"], "sm"
)])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `tags` | `string[]` | ✓ | `TagBlock.tags`, 2 values |
| `size` (optional) | `"sm" \| "md" \| "lg"` | ✓ | `TagBlock.size`, 3 values |

### Tag

Styled tag/badge with optional Icon and variant

`Tag(text: string, icon?: Icon, size?: "sm" | "md" | "lg", variant?: "neutral" | "info" | "success" | "warning" | "danger")`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/Tag-dark.png">
  <img alt="Tag example" src="components/Tag-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([Tag("Surveyed", Icon("check"),
  "md", "success"
)])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `text` | `string` | ✓ | `Tag.text`, 2 values |
| `icon` (optional) | `Icon` | ✓ | `Tag.icon`, 2 values |
| `size` (optional) | `"sm" \| "md" \| "lg"` | ✓ | `Tag.size`, 3 values |
| `variant` (optional) | `"neutral" \| "info" \| "success" \| "warning" \| "danger"` | ✓ | `Tag.variant`, 5 values |

### Icon

A lucide icon by kebab-case name (e.g. 'circle-check'). Optional category picks a topical fallback when the name doesn't resolve.

`Icon(name: string, category?: string)`

Shown in the [IconButton](#iconbutton) example.

| Prop | Type | Supported | Test |
|---|---|---|---|
| `name` | `string` | ✓ | `Icon.name`, 2 values |
| `category` (optional) | `string` | ✓ | `Icon.category`, 2 values |

### EntityList

Two-column key/value rows (left label, right value). size 'default' supports optional header and footer rows; rightVariant 'number' uses tabular numbers.

`EntityList(rows?: {left: string, right: string, rightVariant?: "text" | "number"}[], size?: "small" | "default", header?: {left: string, right: string, rightVariant?: "text" | "number"}, footer?: {left: string, right: string, rightVariant?: "text" | "number"})`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/EntityList-dark.png">
  <img alt="EntityList example" src="components/EntityList-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([EntityList([
  {left: "Ascent", right: "720 m"},
  {left: "Descent", right: "610 m"}
])])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `rows` | `object[]` | ✓ | `EntityList.rows`, 2 values |
| `rows[].left` | `string` | ✓ | `EntityList.rows[].left`, 2 values |
| `rows[].right` | `string` | ✓ | `EntityList.rows[].right`, 2 values |
| `rows[].rightVariant` | `"text" \| "number"` | ✓ | `EntityList.rows[].rightVariant`, 2 values |
| `size` | `"small" \| "default"` | ✓ | `EntityList.size`, 2 values |
| `header` (optional) | `object` | ✓ | `EntityList.header`, 2 values |
| `header.left` | `string` | ✓ | `EntityList.header.left`, 2 values |
| `header.right` | `string` | ✓ | `EntityList.header.right`, 2 values |
| `header.rightVariant` | `"text" \| "number"` | ✓ | `EntityList.header.rightVariant`, 2 values |
| `footer` (optional) | `object` | ✓ | `EntityList.footer`, 2 values |
| `footer.left` | `string` | ✓ | `EntityList.footer.left`, 2 values |
| `footer.right` | `string` | ✓ | `EntityList.footer.right`, 2 values |
| `footer.rightVariant` | `"text" \| "number"` | ✓ | `EntityList.footer.rightVariant`, 2 values |

### ListBlock

A list of items with number or image indicators. Each item can optionally have an action. size small renders a compact list.

`ListBlock(items: ListItem[], variant?: "number" | "image", size?: "default" | "small")`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/ListBlock-dark.png">
  <img alt="ListBlock, ListItem example" src="components/ListBlock-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([ListBlock([
  ListItem("Trailhead", "08:30"),
  ListItem("Summit", "11:45"),
  ListItem("Shelter", "13:10")
], "number")])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `items` | `ListItem[]` | ✓ | `ListBlock.items`, 2 values |
| `variant` (optional) | `"number" \| "image"` | ✓ | `ListBlock.variant`, 2 values |
| `size` (optional) | `"default" \| "small"` | ✓ | `ListBlock.size`, 2 values |

### ListItem

Item in a ListBlock — displays a title with an optional subtitle and image. When action is provided, the item becomes clickable.

`ListItem(title: string, subtitle?: string, image?: {src: string, alt: string}, actionLabel?: string, action?: ActionExpression)`

Shown in the [ListBlock](#listblock) example.

| Prop | Type | Supported | Test |
|---|---|---|---|
| `title` | `string` | ✓ | `ListItem.title`, 2 values |
| `subtitle` (optional) | `string` | ✓ | `ListItem.subtitle`, 2 values |
| `image` (optional) | `object` | ✓ | `ListItem.image`, 2 values |
| `image.src` | `string` | ✓ | `ListItem.image.src`, 2 values |
| `image.alt` | `string` | ✓ | `ListItem.image.alt`, 2 values |
| `actionLabel` (optional) | `string` | ✓ | `ListItem.actionLabel`, 2 values |
| `action` (optional) | `ActionExpression` | ✓ | `ListItem.action`, 3 values |

## Cards

### Text

Plain text line with optional subtext. variant 'number' uses tabular number styling; subtextVariant 'metric' colors a leading +/- subtext green/red.

`Text(variant?: "text" | "number", value: string, subtext?: string, subtextVariant?: "text" | "number" | "metric", size?: "xs" | "sm" | "md" | "lg")`

Shown in the [CompositeCardBlock](#compositecardblock) example.

| Prop | Type | Supported | Test |
|---|---|---|---|
| `variant` | `"text" \| "number"` | ✓ | `Text.variant`, 2 values |
| `value` | `string` | ✓ | `Text.value`, 2 values |
| `subtext` (optional) | `string` | ✓ | `Text.subtext`, 2 values |
| `subtextVariant` | `"text" \| "number" \| "metric"` | ✓ | `Text.subtextVariant`, 3 values |
| `size` | `"xs" \| "sm" \| "md" \| "lg"` | ✓ | `Text.size`, 4 values |

### BoldText

Emphasized (bold) text line with optional subtext. variant 'number' uses tabular number styling; subtextVariant 'metric' colors a leading +/- subtext green/red.

`BoldText(variant?: "text" | "number", value: string, subtext?: string, subtextVariant?: "text" | "number" | "metric", size?: "xs" | "sm" | "md" | "lg")`

Shown in the [CompositeCardBlock](#compositecardblock) example.

| Prop | Type | Supported | Test |
|---|---|---|---|
| `variant` | `"text" \| "number"` | ✓ | `BoldText.variant`, 2 values |
| `value` | `string` | ✓ | `BoldText.value`, 2 values |
| `subtext` (optional) | `string` | ✓ | `BoldText.subtext`, 2 values |
| `subtextVariant` | `"text" \| "number" \| "metric"` | ✓ | `BoldText.subtextVariant`, 3 values |
| `size` | `"xs" \| "sm" \| "md" \| "lg"` | ✓ | `BoldText.size`, 4 values |

### IconText

An icon badge with a title and optional subtitle, laid out horizontally or vertically. iconVariant sets the badge color.

`IconText(icon: Icon, iconVariant?: "neutral" | "info" | "success" | "warning" | "danger" | "inverted" | "filled" | "soft", iconSize?: "xs" | "s" | "m" | "l" | "xl" | "sm" | "md" | "lg", title: string, subtitle?: string, bold?: boolean, layout?: "horizontal" | "vertical")`

Shown in the [SnippetCardBlock](#snippetcardblock) example.

| Prop | Type | Supported | Test |
|---|---|---|---|
| `icon` | `Icon` | ✓ | `IconText.icon`, 2 values |
| `iconVariant` | `"neutral" \| "info" \| "success" \| "warning" \| "danger" \| "inverted" \| "filled" \| ...` | ✓ | `IconText.iconVariant`, 8 values |
| `iconSize` | `"xs" \| "s" \| "m" \| "l" \| "xl" \| "sm" \| "md" \| "lg"` | ✓ | `IconText.iconSize`, 8 values |
| `title` | `string` | ✓ | `IconText.title`, 2 values |
| `subtitle` (optional) | `string` | ✓ | `IconText.subtitle`, 2 values |
| `bold` | `boolean` | ✓ | `IconText.bold`, 2 values |
| `layout` | `"horizontal" \| "vertical"` | ✓, swaps the control | `IconText.layout`, 2 values |

### ImageText

A small square image (thumbnail/avatar) with a title and optional subtitle. src must be a real image URL.

`ImageText(src: string, alt?: string, title: string, subtitle?: string, bold?: boolean, layout?: "horizontal" | "vertical", imageSize?: number)`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/ImageText-dark.png">
  <img alt="ImageText example" src="components/ImageText-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([ImageText("SAMPLE", "Contours",
  "North ridge", "Sheet 4", true, "horizontal", 64
)])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `src` | `string` | ✓ | `ImageText.src`, 2 values |
| `alt` (optional) | `string` | ✓ | `ImageText.alt`, 2 values |
| `title` | `string` | ✓ | `ImageText.title`, 2 values |
| `subtitle` (optional) | `string` | ✓ | `ImageText.subtitle`, 2 values |
| `bold` | `boolean` | ✓ | `ImageText.bold`, 2 values |
| `layout` | `"horizontal" \| "vertical"` | ✓, swaps the control | `ImageText.layout`, 2 values |
| `imageSize` (optional) | `number` | ✓ | `ImageText.imageSize`, 3 values |

### ImageTextLarge

A full-width banner image above a bold title and optional subtitle. src must be a real image URL.

`ImageTextLarge(src: string, alt?: string, title: string, subtitle?: string, bold?: boolean)`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/ImageTextLarge-dark.png">
  <img alt="ImageTextLarge example" src="components/ImageTextLarge-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([ImageTextLarge("SAMPLE",
  "Contours", "North ridge", "Sheet 4", true
)])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `src` | `string` | ✓ | `ImageTextLarge.src`, 2 values |
| `alt` (optional) | `string` | ✓ | `ImageTextLarge.alt`, 2 values |
| `title` | `string` | ✓ | `ImageTextLarge.title`, 2 values |
| `subtitle` (optional) | `string` | ✓ | `ImageTextLarge.subtitle`, 2 values |
| `bold` | `boolean` | ✓ | `ImageTextLarge.bold`, 2 values |

### MetricIndicatorInline

Headline metric value with an optional +/- percentage trend and subtext, all on one line.

`MetricIndicatorInline(value: string, subtext?: string, trend?: {direction: "up" | "down", value: number})`

Shown in the [OverviewCardBlock](#overviewcardblock) example.

| Prop | Type | Supported | Test |
|---|---|---|---|
| `value` | `string` | ✓ | `MetricIndicatorInline.value`, 2 values |
| `subtext` (optional) | `string` | ✓ | `MetricIndicatorInline.subtext`, 2 values |
| `trend` (optional) | `object` | ✓ | `MetricIndicatorInline.trend`, 2 values |
| `trend.direction` | `"up" \| "down"` | ✓ | `MetricIndicatorInline.trend.direction`, 2 values |
| `trend.value` | `number` | ✓ | `MetricIndicatorInline.trend.value`, 2 values |

### MetricIndicatorWithStrikethrough

Headline metric value with an optional struck-through previousValue, a +/- percentage trend, and subtext below.

`MetricIndicatorWithStrikethrough(value: string, subtext?: string, previousValue?: string, trend?: {direction: "up" | "down", value: number})`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/MetricIndicatorWithStrikethrough-dark.png">
  <img alt="MetricIndicatorWithStrikethrough example" src="components/MetricIndicatorWithStrikethrough-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([MetricIndicatorWithStrikethrough(
  "$18", "Map case", "$24",
  {direction: "down", value: 25}
)])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `value` | `string` | ✓ | `MetricIndicatorWithStrikethrough.value`, 2 values |
| `subtext` (optional) | `string` | ✓ | `MetricIndicatorWithStrikethrough.subtext`, 2 values |
| `previousValue` (optional) | `string` | ✓ | `MetricIndicatorWithStrikethrough.previousValue`, 2 values |
| `trend` (optional) | `object` | ✓ | `MetricIndicatorWithStrikethrough.trend`, 2 values |
| `trend.direction` | `"up" \| "down"` | ✓ | `MetricIndicatorWithStrikethrough.trend.direction`, 2 values |
| `trend.value` | `number` | ✓ | `MetricIndicatorWithStrikethrough.trend.value`, 2 values |

### SnippetCardItem

One row-style snippet card: a label on the left (IconText or ImageText) and an optional value on the right (Text or BoldText).

`SnippetCardItem(id?: string, lhs: IconText | ImageText, rhs?: Text | BoldText)`

Shown in the [SnippetCardBlock](#snippetcardblock) example.

| Prop | Type | Supported | Test |
|---|---|---|---|
| `id` (optional) | `string` | ✓ | `SnippetCardItem.id`, 2 values |
| `lhs` | `IconText \| ImageText` | ✓ | `SnippetCardItem.lhs`, 2 values |
| `rhs` (optional) | `Text \| BoldText` | ✓ | `SnippetCardItem.rhs`, 3 values |

### SnippetCardBlock

A responsive grid of compact label/value cards (2 per row) for showing several short facts side by side; optionally clickable with a shared action.

`SnippetCardBlock(items: SnippetCardItem[], layout?: "grid", responsive?: boolean, action?: ActionExpression, gap?: number | string)`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/SnippetCardBlock-dark.png">
  <img alt="SnippetCardBlock, SnippetCardItem, IconText example" src="components/SnippetCardBlock-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([SnippetCardBlock([
  SnippetCardItem("a", title, value)
], "grid")])
title = IconText(Icon("map-pin"),
  "neutral", "m", "Distance", "Round trip")
value = BoldText("number", "12 km")
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `items` | `SnippetCardItem[]` | ✓ | `SnippetCardBlock.items`, 2 values |
| `layout` | `"grid"` | ✓ | `SnippetCardBlock.layout`, 1 value |
| `responsive` | `boolean` | ✓ | `SnippetCardBlock.responsive`, 2 values |
| `action` (optional) | `ActionExpression` | ✓ | `SnippetCardBlock.action`, 2 values |
| `gap` (optional) | `number \| string` | ✓ | `SnippetCardBlock.gap`, 4 values |

### OverviewCardItem

One overview card: a heading slot at the top (IconText, ImageText or Text) and an optional MetricIndicatorInline at the bottom.

`OverviewCardItem(id?: string, top: IconText | ImageText | Text, bottom?: MetricIndicatorInline)`

Shown in the [OverviewCardBlock](#overviewcardblock) example.

| Prop | Type | Supported | Test |
|---|---|---|---|
| `id` (optional) | `string` | ✓ | `OverviewCardItem.id`, 2 values |
| `top` | `IconText \| ImageText \| Text` | ✓ | `OverviewCardItem.top`, 3 values |
| `bottom` (optional) | `MetricIndicatorInline` | ✓ | `OverviewCardItem.bottom`, 2 values |

### OverviewCardBlock

A grid or horizontal carousel of compact overview cards, each with a heading (icon/image/text) on top and an inline metric below; optionally clickable with a shared action.

`OverviewCardBlock(items: OverviewCardItem[], layout?: "grid" | "carousel", responsive?: boolean, action?: ActionExpression, gap?: number | string)`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/OverviewCardBlock-dark.png">
  <img alt="OverviewCardBlock, OverviewCardItem, MetricIndicatorInline example" src="components/OverviewCardBlock-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([OverviewCardBlock([
  OverviewCardItem("a", title, metric)
], "grid")])
title = IconText(Icon("activity"),
  "neutral", "m", "Footfall", "Visitors")
metric = MetricIndicatorInline("2,310",
  "Last week", {direction: "up", value: 5})
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `items` | `OverviewCardItem[]` | ✓ | `OverviewCardBlock.items`, 2 values |
| `layout` | `"grid" \| "carousel"` | ✓ | `OverviewCardBlock.layout`, 2 values |
| `responsive` | `boolean` | ✓ | `OverviewCardBlock.responsive`, 2 values |
| `action` (optional) | `ActionExpression` | ✓ | `OverviewCardBlock.action`, 2 values |
| `gap` (optional) | `number \| string` | ✓ | `OverviewCardBlock.gap`, 4 values |

### ContextCardItem

A single card inside a ContextCardBlock: a title (plain string or Tag), an optional markdown body, and an optional gray tint or background image.

`ContextCardItem(id?: string, title: string | Tag, body?: string, bgColor?: "gray", bgImageSrc?: string, bgImageAlt?: string)`

Shown in the [ContextCardBlock](#contextcardblock) example.

| Prop | Type | Supported | Test |
|---|---|---|---|
| `id` (optional) | `string` | ✓ | `ContextCardItem.id`, 2 values |
| `title` | `string \| Tag` | ✓ | `ContextCardItem.title`, 2 values |
| `body` (optional) | `string` | ✓ | `ContextCardItem.body`, 2 values |
| `bgColor` (optional) | `"gray"` | ✓ | `ContextCardItem.bgColor`, 1 value |
| `bgImageSrc` (optional) | `string` | ✓ | `ContextCardItem.bgImageSrc`, 2 values |
| `bgImageAlt` (optional) | `string` | ✓ | `ContextCardItem.bgImageAlt`, 2 values |

### ContextCardBlock

A grid or carousel of compact tinted context cards (title or tag plus a short bold body); an optional action makes every card clickable.

`ContextCardBlock(items: ContextCardItem[], layout?: "grid" | "carousel", responsive?: boolean, action?: ActionExpression, gap?: number | string)`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/ContextCardBlock-dark.png">
  <img alt="ContextCardBlock, ContextCardItem example" src="components/ContextCardBlock-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([ContextCardBlock([
  ContextCardItem("n", "North trail",
    "Expect **snow** above 900 m."),
  ContextCardItem("s", "South trail",
    "Bridge closed for repairs.")
], "grid")])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `items` | `ContextCardItem[]` | ✓ | `ContextCardBlock.items`, 2 values |
| `layout` | `"grid" \| "carousel"` | ✓ | `ContextCardBlock.layout`, 2 values |
| `responsive` | `boolean` | ✓ | `ContextCardBlock.responsive`, 2 values |
| `action` (optional) | `ActionExpression` | ✓ | `ContextCardBlock.action`, 2 values |
| `gap` (optional) | `number \| string` | ✓ | `ContextCardBlock.gap`, 4 values |

### CompositeCardItem

A single card inside a CompositeCardBlock: an optional header (icon/image/text), a stack of body elements (text, metrics, charts, lists, tags), and an optional price/button footer.

`CompositeCardItem(id?: string, header?: IconText | ImageText | ImageTextLarge | Text | Image, body?: component[], footer?: {price?: BoldText | MetricIndicatorWithStrikethrough, button?: Button})`

Shown in the [CompositeCardBlock](#compositecardblock) example.

| Prop | Type | Supported | Test |
|---|---|---|---|
| `id` (optional) | `string` | ✓ | `CompositeCardItem.id`, 2 values |
| `header` (optional) | `component` | ✓ | `CompositeCardItem.header`, 4 values |
| `body` | `component[]` | ✓ | `CompositeCardItem.body`, 2 values |
| `footer` (optional) | `object` | ✓ | `CompositeCardItem.footer`, 2 values |
| `footer.price` (optional) | `BoldText \| MetricIndicatorWithStrikethrough` | ✓ | `CompositeCardItem.footer.price`, 2 values |
| `footer.button` (optional) | `Button` | ✓ | `CompositeCardItem.footer.button`, 2 values |

### CompositeCardBlock

A two-per-row grid or carousel of rich cards, each with an optional header, stacked body content (text, metrics, charts, lists, tags) and a price/button footer; an optional action makes every card clickable.

`CompositeCardBlock(items: CompositeCardItem[], layout?: "grid" | "carousel", responsive?: boolean, action?: ActionExpression, gap?: number | string)`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/CompositeCardBlock-dark.png">
  <img alt="CompositeCardBlock, CompositeCardItem, Text, BoldText example" src="components/CompositeCardBlock-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([CompositeCardBlock([
  CompositeCardItem("kit", title, [detail],
    {price: price})
], "grid")])
title = Text("text", "Map case")
detail = Text("text", "Waterproof", "A4")
price = BoldText("number", "$19", "per case")
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `items` | `CompositeCardItem[]` | ✓ | `CompositeCardBlock.items`, 2 values |
| `layout` | `"grid" \| "carousel"` | ✓ | `CompositeCardBlock.layout`, 2 values |
| `responsive` | `boolean` | ✓ | `CompositeCardBlock.responsive`, 2 values |
| `action` (optional) | `ActionExpression` | ✓ | `CompositeCardBlock.action`, 2 values |
| `gap` (optional) | `number \| string` | ✓ | `CompositeCardBlock.gap`, 4 values |

### VisualCardItem

A single photo-first card inside a VisualCardBlock: a BoldText body panel, an optional Tag, and a background image (bgImageSrc must be a real URL; bgImageAlt is its alt text).

`VisualCardItem(body: BoldText, id?: string, bgImageSrc?: string, tag?: Tag, bgImageAlt?: string)`

Shown in the [VisualCardBlock](#visualcardblock) example.

| Prop | Type | Supported | Test |
|---|---|---|---|
| `body` | `BoldText` | ✓ | `VisualCardItem.body`, 2 values |
| `id` (optional) | `string` | ✓ | `VisualCardItem.id`, 2 values |
| `bgImageSrc` (optional) | `string` | ✓ | `VisualCardItem.bgImageSrc`, 2 values |
| `tag` (optional) | `Tag` | ✓ | `VisualCardItem.tag`, 2 values |
| `bgImageAlt` (optional) | `string` | ✓ | `VisualCardItem.bgImageAlt`, 2 values |

### VisualCardBlock

A grid or carousel of photo-first cards: a full-bleed background image with a tag on top and a bold text panel at the bottom; an optional action makes every card clickable.

`VisualCardBlock(items: VisualCardItem[], layout?: "grid" | "carousel", responsive?: boolean, action?: ActionExpression, gap?: number | string)`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/VisualCardBlock-dark.png">
  <img alt="VisualCardBlock, VisualCardItem example" src="components/VisualCardBlock-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Stack([VisualCardBlock([
  VisualCardItem(BoldText("text", "North ridge"),
    "a", "SAMPLE", Tag("1:500"), "Contours")
], "grid")])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `items` | `VisualCardItem[]` | ✓ | `VisualCardBlock.items`, 2 values |
| `layout` | `"grid" \| "carousel"` | ✓ | `VisualCardBlock.layout`, 2 values |
| `responsive` | `boolean` | ✓ | `VisualCardBlock.responsive`, 2 values |
| `action` (optional) | `ActionExpression` | ✓ | `VisualCardBlock.action`, 2 values |
| `gap` (optional) | `number \| string` | ✓ | `VisualCardBlock.gap`, 4 values |

## Chat library

The chat library reuses the standard components and draws these six itself.

### Card (chat library)

Vertical container for all content in a chat response. Children stack top to bottom automatically. Optional sources ([{ title, sourceName, url }]) render as a Sources strip at the bottom and back inline [n] citations in TextContent.

`Card(children: component[], sources?: {url?: string, title: string, sourceName: string}[])`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/chat-Card-dark.png">
  <img alt="Card, TextContent example" src="components/chat-Card-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Card([
  TextContent("Ferry times", "large-heavy"),
  TextContent("The first boat leaves at **06:40** and the last at 21:15 [1]."),
  TextContent("Times change in winter.", "small")
], [
  {url: "https://example.com/ferries", title: "Harbour timetable", sourceName: "Port office"}
])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `children` | `component[]` | ✓ | `chat:Card.children`, 2 values |
| `sources` (optional) | `object[]` | ✓ | `chat:Card.sources`, 3 values |
| `sources[].url` (optional) | `string` | ✓ | `chat:Card.sources[].url`, 2 values |
| `sources[].title` | `string` | ✓ | `chat:Card.sources[].title`, 2 values |
| `sources[].sourceName` | `string` | ✓ | `chat:Card.sources[].sourceName`, 2 values |

### TextContent (chat library)

Text block. Supports markdown. Optional size: "small" | "default" | "large" | "small-heavy" | "large-heavy".

`TextContent(text: string, size?: "small" | "default" | "large" | "small-heavy" | "large-heavy")`

Shown in the [Card](#card-chat-library) example.

| Prop | Type | Supported | Test |
|---|---|---|---|
| `text` | `string` | ✓ | `chat:TextContent.text`, 3 values |
| `size` (optional) | `"small" \| "default" \| "large" \| "small-heavy" \| "large-heavy"` | ✓ | `chat:TextContent.size`, 5 values |

### FollowUpBlock (chat library)

List of clickable follow-up suggestions placed at the end of a response

`FollowUpBlock(items: FollowUpItem[])`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/chat-FollowUpBlock-dark.png">
  <img alt="FollowUpBlock, FollowUpItem example" src="components/chat-FollowUpBlock-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Card([
  TextContent("Anything else?"),
  FollowUpBlock([
    FollowUpItem("Show the return times"),
    FollowUpItem("Compare with the express")
  ])
])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `items` | `FollowUpItem[]` | ✓ | `chat:FollowUpBlock.items`, 2 values |

### FollowUpItem (chat library)

Clickable follow-up suggestion — when clicked, sends text as user message

`FollowUpItem(text: string)`

Shown in the [FollowUpBlock](#followupblock-chat-library) example.

| Prop | Type | Supported | Test |
|---|---|---|---|
| `text` | `string` | ✓ | `chat:FollowUpItem.text`, 2 values |

### SectionBlock (chat library)

Collapsible accordion sections. Auto-opens sections as they stream in. Use SectionItem for each section.

`SectionBlock(sections: SectionItem[], isFoldable?: boolean)`

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="components/chat-SectionBlock-dark.png">
  <img alt="SectionBlock, SectionItem example" src="components/chat-SectionBlock-light.png" width="600">
</picture>

<details><summary>Source</summary>

```openui
root = Card([SectionBlock([
  SectionItem("route", "Route", [
    TextContent("Kyoto to Osaka by the local line.")
  ]),
  SectionItem("cost", "Cost", [
    TextContent("About 580 yen each way.")
  ])
], true)])
```

</details>

| Prop | Type | Supported | Test |
|---|---|---|---|
| `sections` | `SectionItem[]` | ✓ | `chat:SectionBlock.sections`, 2 values |
| `isFoldable` (optional) | `boolean` | ✓ | `chat:SectionBlock.isFoldable`, 2 values |

### SectionItem (chat library)

Section with a label and collapsible content — used inside SectionBlock

`SectionItem(value: string, trigger: string, content: component[])`

Shown in the [SectionBlock](#sectionblock-chat-library) example.

| Prop | Type | Supported | Test |
|---|---|---|---|
| `value` | `string` | ✓ | `chat:SectionItem.value`, 2 values |
| `trigger` | `string` | ✓ | `chat:SectionItem.trigger`, 2 values |
| `content` | `component[]` | ✓ | `chat:SectionItem.content`, 2 values |

## Totals

The chat library adds 14 props across 6 components; 14 supported.

332 props across 82 components; 332 supported.
