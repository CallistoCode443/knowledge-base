import { ref, onMounted, computed } from "vue";
import { useRoute } from "vue-router";
import { api, message } from "../../shared/api/client";
import type { Doc } from "../../shared/types";
import { useSession } from "../auth/session";
export function useDocument() {
  const session = useSession(),
    id = useRoute().params.id,
    path = "/documents/" + id;
  const doc = ref<Doc>(),
    error = ref(""),
    owner = computed(
      () => !!doc.value && doc.value.owner.id === session.user?.id,
    );
  onMounted(async () => {
    if (id)
      try {
        doc.value = await api<Doc>(path);
      } catch (e) {
        error.value = message(e);
      }
  });
  return { doc, error, owner, path, id };
}
