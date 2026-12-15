import { reactive } from 'vue'

export const toastState = reactive({
  message: '',
  kind: 'info',
  visible: false
})

let timer

export function notify(message, kind = 'info') {
  if (timer) {
    window.clearTimeout(timer)
  }
  toastState.message = message
  toastState.kind = kind
  toastState.visible = true
  timer = window.setTimeout(() => {
    toastState.visible = false
  }, 2800)
}

export function dismissToast() {
  toastState.visible = false
}
