import { createApp } from 'vue'
import { createPinia } from 'pinia'
import {
  Button,
  Cell,
  CellGroup,
  Field,
  Icon,
  List,
  Loading,
  NumberKeyboard,
  Picker,
  Popup,
  PullRefresh,
  Skeleton,
  SwipeCell,
  Switch,
  Tabbar,
  TabbarItem,
  Uploader
} from 'vant'
import 'vant/lib/index.css'
import '@/styles/index.scss'
import App from './App.vue'
import router from './router'

const app = createApp(App)

app.use(createPinia())
app.use(router)
app.use(Button)
app.use(Cell)
app.use(CellGroup)
app.use(Field)
app.use(Icon)
app.use(List)
app.use(Loading)
app.use(NumberKeyboard)
app.use(Picker)
app.use(Popup)
app.use(PullRefresh)
app.use(Skeleton)
app.use(SwipeCell)
app.use(Switch)
app.use(Tabbar)
app.use(TabbarItem)
app.use(Uploader)

app.mount('#app')
