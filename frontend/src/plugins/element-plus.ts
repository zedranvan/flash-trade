import type { App } from 'vue'
import {
  ElDialog,
  ElDropdown,
  ElDropdownItem,
  ElDropdownMenu,
  ElSkeleton,
  ElSkeletonItem,
} from 'element-plus'

const storefrontComponents = [
  ElDialog,
  ElDropdown,
  ElDropdownItem,
  ElDropdownMenu,
  ElSkeleton,
  ElSkeletonItem,
]

export function registerElementPlus(app: App) {
  for (const component of storefrontComponents) {
    app.use(component)
  }
}
