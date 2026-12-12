import { createApp } from 'vue'
import { createPinia } from 'pinia'
import '@fontsource-variable/plus-jakarta-sans'
import 'element-plus/dist/index.css'
import './styles/theme.css'
import App from './App.vue'
import router from './router'
import { registerElementPlus } from './plugins/element-plus'

const app = createApp(App)
app.use(createPinia())
app.use(router)
registerElementPlus(app)
app.mount('#app')
