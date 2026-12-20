{{- define "iboot-service.fullname" -}}
{{- .Values.name -}}
{{- end -}}

{{- define "iboot-service.namespace" -}}
{{ .Values.namespace | default .Release.Namespace }}
{{- end -}}

{{- define "iboot-service.labels" -}}
{{- include "iboot.labels" (dict "name" .Values.name "release" .Release.Name "chart" .Chart.Name "version" .Chart.Version) -}}
{{- end -}}

{{- define "iboot-service.selectorLabels" -}}
{{- include "iboot.selectorLabels" (dict "name" .Values.name "release" .Release.Name) -}}
{{- end -}}

{{- define "iboot-service.secretName" -}}
{{- printf "%s-secret" .Values.name -}}
{{- end -}}

{{- define "iboot-service.configMapName" -}}
{{- printf "%s-config" .Values.name -}}
{{- end -}}

{{- define "iboot-service.image" -}}
{{- $repo := .Values.image.repository | default .Values.name -}}
{{- $tags := .Values.imageTags | default dict -}}
{{- $tag := .Values.image.tag | default (index $tags .Values.name) | default "local" -}}
{{- include "iboot.image" (dict "repository" $repo "tag" $tag) -}}
{{- end -}}
