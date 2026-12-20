{{/*
通用标签。调用：include "iboot.labels" (dict "name" .Values.name "release" .Release.Name "chart" .Chart.Name "version" .Chart.Version)
*/}}
{{- define "iboot.labels" -}}
app.kubernetes.io/name: {{ .name }}
app.kubernetes.io/instance: {{ .release }}
app.kubernetes.io/managed-by: Helm
helm.sh/chart: {{ .chart }}-{{ .version }}
{{- end -}}

{{/*
选择器标签，仅保留稳定标识，升级时不变。
*/}}
{{- define "iboot.selectorLabels" -}}
app.kubernetes.io/name: {{ .name }}
app.kubernetes.io/instance: {{ .release }}
{{- end -}}

{{/*
镜像引用。image.repository 为空时使用 name 的本地镜像名。
*/}}
{{- define "iboot.image" -}}
{{- printf "%s:%s" (.repository) (.tag) -}}
{{- end -}}
