import { createApp } from "vue";
import { createPinia } from "pinia";
import { AllCommunityModule, ModuleRegistry } from "ag-grid-community";
import App from "./TabShell.vue";
import "./style.scss";
ModuleRegistry.registerModules([AllCommunityModule]);
createApp(App).use(createPinia()).mount("#app");
