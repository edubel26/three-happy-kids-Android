package com.example.emy.modules.cliente.presentation.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.emy.global.session.TokenManager
import com.example.emy.global.network.ApiClient
import com.example.emy.global.images.RemoteImage
import com.example.emy.modules.cliente.data.models.ClientProfile
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.Response
import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Locale
import java.util.UUID

private data class ClientCartItem(
    val id: Int,
    val name: String,
    val price: BigDecimal,
    val quantity: Int,
    val stock: Int,
    val image: String?,
    val size: String?,
    val color: String?
) {
    val subtotal: BigDecimal get() = price.multiply(BigDecimal.valueOf(quantity.toLong()))
}

private data class ClientOrder(
    val id: String,
    val date: String,
    val status: String,
    val total: BigDecimal,
    val address: String,
    val city: String,
    val payment: String,
    val products: List<ClientOrderItem>
)

private data class ClientOrderItem(
    val name: String,
    val quantity: Int,
    val subtotal: BigDecimal,
    val size: String?,
    val color: String?
)

private data class ClientFavorite(
    val id: Int,
    val name: String,
    val price: String,
    val image: String?
)

private class ClientDataException(message: String) : Exception(message)

private fun JsonObject.string(vararg keys: String): String? =
    keys.firstNotNullOfOrNull { key ->
        get(key)?.takeIf { it.isJsonPrimitive && !it.isJsonNull }
            ?.asString?.takeIf(String::isNotBlank)
    }

private fun JsonObject.decimal(vararg keys: String): BigDecimal? =
    string(*keys)?.replace(",", "")?.toBigDecimalOrNull()?.takeIf { it.signum() >= 0 }

private fun JsonObject.integer(vararg keys: String): Int? =
    string(*keys)?.toIntOrNull()

private fun JsonElement?.objectArray(key: String): List<JsonObject> =
    this?.takeIf(JsonElement::isJsonObject)?.asJsonObject?.get(key)
        ?.takeIf { it.isJsonArray }?.asJsonArray
        ?.mapNotNull { it.takeIf(JsonElement::isJsonObject)?.asJsonObject }
        .orEmpty()

private fun cartItems(body: JsonElement?): List<ClientCartItem> =
    body.objectArray("cart").mapNotNull { item ->
        val id = item.integer("id", "id_producto") ?: throw ClientDataException("La API devolvió un producto no válido.")
        val quantity = item.integer("cantidad", "quantity")
            ?.takeIf { it > 0 } ?: throw ClientDataException("La API devolvió una cantidad no válida.")
        val price = item.decimal("precioVenta", "precio_venta", "precio", "price")
            ?: throw ClientDataException("No se pudo verificar el precio de un producto.")
        ClientCartItem(
            id = id,
            name = item.string("nombre", "nombre_producto", "name") ?: "Producto",
            price = price,
            quantity = quantity,
            stock = item.integer("stock", "existencias")?.coerceAtLeast(0) ?: 0,
            image = productImage(item) ?: referentialImage(item),
            size = item.string("talla", "size"),
            color = item.string("color", "colour")
        )
    }

private fun favoriteItems(body: JsonElement?): List<ClientFavorite> =
    body.objectArray("favorites").mapNotNull { item ->
        val id = item.integer("id", "id_producto") ?: return@mapNotNull null
        ClientFavorite(
            id = id,
            name = item.string("nombre", "nombre_producto") ?: "Producto",
            price = item.decimal("precioVenta", "precio_venta", "precio")
                ?.let(::currency) ?: "Precio no disponible",
            image = productImage(item)
        )
    }

private fun parseOrders(body: JsonElement?): List<ClientOrder> =
    body.objectArray("orders").mapNotNull { order ->
        val id = order.string("id") ?: throw ClientDataException("La API devolvió un pedido no válido.")
        val products = order.get("productos")?.takeIf { it.isJsonArray }?.asJsonArray
            ?.mapNotNull { value ->
                if (!value.isJsonObject) return@mapNotNull null
                val item = value.asJsonObject
                ClientOrderItem(
                    name = item.string("nombre") ?: "Producto",
                    quantity = item.integer("cantidad")?.takeIf { it > 0 }
                        ?: throw ClientDataException("La API devolvió una cantidad de pedido no válida."),
                    subtotal = item.decimal("subtotal")
                        ?: throw ClientDataException("No se pudo verificar el subtotal de un pedido."),
                    size = item.string("talla"),
                    color = item.string("color")
                )
            }.orEmpty()
        ClientOrder(
            id = id,
            date = order.string("fecha") ?: "Fecha no disponible",
            status = order.string("estado") ?: "Estado no disponible",
            total = order.decimal("total")
                ?: throw ClientDataException("No se pudo verificar el total de un pedido."),
            address = order.string("direccion").orEmpty(),
            city = order.string("ciudad").orEmpty(),
            payment = order.string("pago").orEmpty(),
            products = products
        )
    }

private fun apiError(response: Response<JsonElement>, fallback: String): String {
    val raw = response.errorBody()?.string()
    return raw?.let {
        runCatching { JsonParser().parse(it).asJsonObject.string("error", "message") }.getOrNull()
    } ?: fallback
}

private fun currency(value: BigDecimal): String =
    NumberFormat.getCurrencyInstance(Locale.forLanguageTag("es-CO"))
        .apply { maximumFractionDigits = 0 }
        .format(value)

@Composable
fun ClientModuleContent(
    path: String,
    resumeKey: Int,
    onBack: () -> Unit,
    onOpenDrawer: () -> Unit,
    onUnauthorized: () -> Unit,
    onOpenCheckout: () -> Unit,
    onOpenCart: () -> Unit,
    onOpenOrders: () -> Unit,
    onOpenProduct: (Int) -> Unit,
    onCatalog: () -> Unit
) {
    Column(    modifier = Modifier.fillMaxSize().imePadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(onClick = onBack) { Text("‹ Volver") }
            OutlinedButton(onClick = onOpenDrawer) { Text("☰ Menú") }
        }
        Box(modifier = Modifier.weight(1f)) {
            when (path) {
                "carrito" -> ClientCartScreen(resumeKey, onUnauthorized, onOpenCheckout, onCatalog, onOpenOrders)
                "confirmar-compra" -> ClientCheckoutScreen(onUnauthorized, onOpenOrders, onOpenCart)
                "mis-pedidos" -> ClientOrdersScreen(resumeKey, onUnauthorized, onCatalog)
                "favoritos" -> ClientFavoritesScreen(resumeKey, onUnauthorized, onCatalog, onOpenProduct)
                "me" -> ClientProfileScreen(resumeKey, onUnauthorized, onBack)
                else -> Text(
                    "Esta sección no está disponible para el módulo Cliente.",
                    modifier = Modifier.padding(24.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ClientFavoritesScreen(
    resumeKey: Int,
    onUnauthorized: () -> Unit,
    onCatalog: () -> Unit,
    onOpenProduct: (Int) -> Unit
) {
    var favorites by remember { mutableStateOf<List<ClientFavorite>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    LaunchedEffect(resumeKey) {
        loading = true
        error = ""
        try {
            val response = ApiClient.service.get("favoritos")
            if (response.code() == 401) onUnauthorized()
            else if (!response.isSuccessful) error = apiError(response, "No se pudieron cargar tus favoritos.")
            else favorites = favoriteItems(response.body())
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: Exception) {
            error = "No se pudo conectar con tus favoritos."
        } finally {
            loading = false
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Mis favoritos", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        if (error.isNotBlank()) ClientMessage(error, true)
        when {
            loading -> BoxedProgress("Cargando tus favoritos…")
            favorites.isEmpty() -> {
                Text("No tienes productos en favoritos.")
                Button(onClick = onCatalog) { Text("Ver productos") }
            }
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(favorites, key = ClientFavorite::id) { favorite ->
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RemoteImage(
                                imagePath = favorite.image,
                                contentDescription = favorite.name,
                                modifier = Modifier.size(82.dp),
                                contentScale = ContentScale.Crop,
                                cacheKey = "${favorite.id}:${favorite.image.orEmpty()}"
                            )
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(favorite.name, fontWeight = FontWeight.SemiBold)
                                Text(favorite.price, color = MaterialTheme.colorScheme.primary)
                                OutlinedButton(onClick = { onOpenProduct(favorite.id) }) {
                                    Text("Ver producto")
                                }
                            }
                            TextButton(
                                enabled = !saving,
                                onClick = {
                                    if (saving) return@TextButton
                                    scope.launch {
                                        saving = true
                                        error = ""
                                        try {
                                            val response = ApiClient.service.delete("favoritos/${favorite.id}")
                                            if (response.code() == 401) onUnauthorized()
                                            else if (response.isSuccessful) {
                                                favorites = favorites.filterNot { it.id == favorite.id }
                                            } else {
                                                error = apiError(response, "No se pudo quitar el favorito.")
                                            }
                                        } catch (exception: CancellationException) {
                                            throw exception
                                        } catch (_: Exception) {
                                            error = "No se pudo actualizar tus favoritos."
                                        } finally {
                                            saving = false
                                        }
                                    }
                                }
                            ) { Text("Quitar", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ClientCartScreen(
    resumeKey: Int,
    onUnauthorized: () -> Unit,
    onCheckout: () -> Unit,
    onCatalog: () -> Unit,
    onOpenOrders: () -> Unit
) {
    var items by remember { mutableStateOf<List<ClientCartItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val mutationLock = remember { java.util.concurrent.atomic.AtomicBoolean(false) }

    suspend fun loadCart() {
        loading = true
        error = ""
        try {
            val response = ApiClient.service.get("carrito")
            if (response.code() == 401) onUnauthorized()
            else if (!response.isSuccessful) error = apiError(response, "No se pudo cargar tu carrito.")
            else items = cartItems(response.body())
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: ClientDataException) {
            error = exception.message ?: "El carrito contiene datos no válidos."
        } catch (_: Exception) {
            error = "No se pudo conectar con tu carrito. Comprueba tu conexión e inténtalo de nuevo."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(resumeKey) { loadCart() }

    fun mutate(action: suspend () -> Response<JsonElement>) {
        if (!mutationLock.compareAndSet(false, true)) return
        scope.launch {
            saving = true
            error = ""
            try {
                val response = action()
                if (response.code() == 401) onUnauthorized()
                else if (response.isSuccessful) items = cartItems(response.body())
                else error = apiError(response, "No se pudo actualizar tu carrito.")
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: ClientDataException) {
                error = exception.message ?: "El historial contiene datos no válidos."
            } catch (_: Exception) {
                error = "No se pudo actualizar tu carrito. Inténtalo de nuevo."
            } finally {
                mutationLock.set(false)
                saving = false
            }
        }
    }

    val total = items.fold(BigDecimal.ZERO) { sum, item -> sum.add(item.subtotal) }
    val unitCount = items.sumOf { it.quantity }
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Mi carrito", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        if (error.isNotBlank()) ClientMessage(error, true)
        when {
            loading -> BoxedProgress("Cargando tu carrito…")
            items.isEmpty() -> {
                Text("Tu carrito está vacío. Agrega productos para continuar.")
                Button(onClick = onCatalog) { Text("Ver catálogo") }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(items, key = ClientCartItem::id) { item ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                RemoteImage(
                                    imagePath = item.image,
                                    contentDescription = item.name,
                                    modifier = Modifier.size(82.dp).clip(RoundedCornerShape(8.dp)),
                                    contentScale = ContentScale.Crop,
                                    cacheKey = "${item.id}:${item.image.orEmpty()}"
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(item.name, fontWeight = FontWeight.SemiBold)
                                    val variant = listOfNotNull(
                                        item.size?.let { "Talla: $it" },
                                        item.color?.let { "Color: $it" }
                                    ).joinToString(" · ")
                                    if (variant.isNotBlank()) Text(variant, style = MaterialTheme.typography.bodySmall)
                                    Text("Unitario: ${currency(item.price)}")
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        OutlinedButton(
                                            onClick = { mutate { ApiClient.service.put("carrito/${item.id}", quantityBody(item.quantity - 1)) } },
                                            enabled = !saving && item.quantity > 1
                                        ) { Text("−") }
                                        Text("${item.quantity}", Modifier.padding(horizontal = 12.dp), fontWeight = FontWeight.Bold)
                                        OutlinedButton(
                                            onClick = { mutate { ApiClient.service.put("carrito/${item.id}", quantityBody(item.quantity + 1)) } },
                                            enabled = !saving && item.quantity < item.stock
                                        ) { Text("+") }
                                    }
                                    Text("Subtotal: ${currency(item.subtotal)}", fontWeight = FontWeight.SemiBold)
                                    Text("Disponibles: ${item.stock}", style = MaterialTheme.typography.bodySmall)
                                }
                                TextButton(
                                    onClick = { mutate { ApiClient.service.delete("carrito/${item.id}") } },
                                    enabled = !saving
                                ) { Text("Eliminar", color = MaterialTheme.colorScheme.error) }
                            }
                        }
                    }
                }
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Resumen del pedido", fontWeight = FontWeight.Bold)
                        Text("Productos ($unitCount unidades)")
                        Text("Envío: Gratis")
                        Text("Total: ${currency(total)}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Button(onClick = onCheckout, enabled = !saving, modifier = Modifier.fillMaxWidth()) {
                            Text("Confirmar compra")
                        }
                        OutlinedButton(onClick = onCatalog, modifier = Modifier.fillMaxWidth()) {
                            Text("Seguir comprando")
                        }
                        TextButton(onClick = onOpenOrders, modifier = Modifier.fillMaxWidth()) {
                            Text("Ver mis pedidos")
                        }
                        TextButton(
                            onClick = { mutate { ApiClient.service.delete("carrito") } },
                            enabled = !saving,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Vaciar carrito", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}

private fun quantityBody(quantity: Int): JsonObject =
    JsonObject().apply { addProperty("quantity", quantity) }

@Composable
private fun ClientCheckoutScreen(
    onUnauthorized: () -> Unit,
    onOrderComplete: () -> Unit,
    onBackToCart: () -> Unit
) {
    var address by rememberSaveable { mutableStateOf("") }
    var city by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var payment by rememberSaveable { mutableStateOf("efectivo") }
    var cart by remember { mutableStateOf<List<ClientCartItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var completed by rememberSaveable { mutableStateOf(false) }
    var orderMessage by rememberSaveable { mutableStateOf("") }
    var requestKey by rememberSaveable { mutableStateOf(UUID.randomUUID().toString()) }
    val submissionLock = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        try {
            val response = ApiClient.service.get("carrito")
            if (response.code() == 401) onUnauthorized()
            else if (!response.isSuccessful) error = apiError(response, "No se pudo revisar tu carrito.")
            else cart = cartItems(response.body())
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: ClientDataException) {
            error = exception.message ?: "El carrito contiene datos no válidos."
        } catch (_: Exception) {
            error = "No se pudo conectar con tu carrito."
        } finally {
            loading = false
        }
    }

    val total = cart.fold(BigDecimal.ZERO) { sum, item -> sum.add(item.subtotal) }
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Confirmar compra", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        if (error.isNotBlank()) ClientMessage(error, true)
        if (completed) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("¡Pedido registrado!", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(orderMessage)
                    Button(onClick = onOrderComplete) { Text("Ver mis pedidos") }
                }
            }
            return@Column
        }
        when {
            loading -> BoxedProgress("Revisando productos…")
            cart.isEmpty() -> {
                Text("No hay productos en tu carrito.")
                OutlinedButton(onClick = onBackToCart) { Text("Volver al carrito") }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Resumen del pedido", fontWeight = FontWeight.Bold)
                                cart.forEach { item ->
                                    Text("${item.name} × ${item.quantity} · ${currency(item.subtotal)}")
                                    val variant = listOfNotNull(
                                        item.size?.let { "Talla $it" },
                                        item.color?.let { "Color $it" }
                                    ).joinToString(" · ")
                                    if (variant.isNotBlank()) Text(variant, style = MaterialTheme.typography.bodySmall)
                                }
                                Text("Envío: Gratis")
                                Text("Total: ${currency(total)}", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    item {
                        OutlinedTextField(
                            value = address,
                            onValueChange = { address = it.take(150); requestKey = UUID.randomUUID().toString() },
                            label = { Text("Dirección de entrega") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            enabled = !submitting,
                            supportingText = { Text("Obligatoria, máximo 150 caracteres") }
                        )
                    }
                    item {
                        OutlinedTextField(
                            value = city,
                            onValueChange = { city = it.take(60); requestKey = UUID.randomUUID().toString() },
                            label = { Text("Ciudad") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            enabled = !submitting
                        )
                    }
                    item {
                        OutlinedTextField(
                            value = phone,
                            onValueChange = { phone = it.filter(Char::isDigit).take(10); requestKey = UUID.randomUUID().toString() },
                            label = { Text("Teléfono de contacto") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            enabled = !submitting,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            supportingText = { Text("Ingresa exactamente 10 números") }
                        )
                    }
                    item { Text("Método de pago", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
                    items(
                        listOf(
                            "efectivo" to "Efectivo contra entrega",
                            "transferencia" to "Transferencia bancaria",
                            "nequi" to "Nequi",
                            "daviplata" to "Daviplata"
                        )
                    ) { (value, label) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(
                                selected = payment == value,
                                onClick = { payment = value; requestKey = UUID.randomUUID().toString() },
                                enabled = !submitting
                            )
                            Text(label)
                        }
                    }
                    item {
                        Button(
                            onClick = {
                                val cleanAddress = address.trim()
                                val cleanCity = city.trim()
                                val cleanPhone = phone.trim()
                                when {
                                    cleanAddress.isBlank() || cleanCity.isBlank() || cleanPhone.isBlank() ->
                                        error = "Completa la dirección, la ciudad y el teléfono."
                                    cleanPhone.length != 10 ->
                                        error = "El teléfono debe tener exactamente 10 números."
                                    cart.any { it.quantity !in 1..it.stock } ->
                                        error = "Revisa las cantidades: hay productos sin existencias suficientes."
                                    !submissionLock.compareAndSet(false, true) -> Unit
                                    else -> {
                                        submitting = true
                                        error = ""
                                        scope.launch {
                                            try {
                                                val order = JsonObject().apply {
                                                    addProperty("direccion", cleanAddress)
                                                    addProperty("ciudad", cleanCity)
                                                    addProperty("telefono", cleanPhone)
                                                    addProperty("pago", payment)
                                                    add("productos", com.google.gson.JsonArray().apply {
                                                        cart.forEach { item ->
                                                            add(JsonObject().apply {
                                                                addProperty("id", item.id)
                                                                addProperty("cantidad", item.quantity)
                                                            })
                                                        }
                                                    })
                                                }
                                                val response = ApiClient.service.post("pedidos", order, requestKey)
                                                when {
                                                    response.code() == 401 -> onUnauthorized()
                                                    !response.isSuccessful -> error = apiError(response, "No se pudo registrar el pedido.")
                                                    else -> {
                                                        val body = response.body()?.takeIf(JsonElement::isJsonObject)?.asJsonObject
                                                        val orderId = body?.string("id")
                                                        val paymentState = body?.string("estadoPago")
                                                        if (body?.get("success")?.takeIf { it.isJsonPrimitive }?.asBoolean != true || orderId == null) {
                                                            error = "El servidor no confirmó el registro del pedido."
                                                        } else {
                                                            orderMessage = if (paymentState.equals("Pendiente", true)) {
                                                                if (payment == "efectivo") {
                                                                    "El pedido #$orderId fue recibido. El pago quedó pendiente contra entrega."
                                                                } else {
                                                                    "El pedido #$orderId fue recibido. El pago quedó pendiente de verificación; no se procesó ningún cobro electrónico."
                                                                }
                                                            } else {
                                                                "El pedido #$orderId fue registrado por el servidor."
                                                            }
                                                            completed = true
                                                        }
                                                    }
                                                }
                                            } catch (exception: CancellationException) {
                                                throw exception
                                            } catch (_: Exception) {
                                                error = "No se pudo confirmar la compra. Revisa tu conexión e inténtalo de nuevo."
                                            } finally {
                                                submissionLock.set(false)
                                                submitting = false
                                            }
                                        }
                                    }
                                }
                            },
                            enabled = !submitting && cart.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (submitting) CircularProgressIndicator(Modifier.size(18.dp))
                            else Text("Realizar pedido")
                        }
                        Text(
                            "El servidor registra el pedido y mantiene el pago pendiente. No hay un cobro electrónico disponible.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(onClick = onBackToCart, enabled = !submitting, modifier = Modifier.fillMaxWidth()) {
                            Text("Volver al carrito")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ClientOrdersScreen(resumeKey: Int, onUnauthorized: () -> Unit, onCatalog: () -> Unit) {
    var orders by remember { mutableStateOf<List<ClientOrder>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var selectedStatus by remember { mutableStateOf("Todos") }

    LaunchedEffect(resumeKey) {
        loading = true
        error = ""
        try {
            val response = ApiClient.service.get("mis-pedidos")
            if (response.code() == 401) onUnauthorized()
            else if (!response.isSuccessful) error = apiError(response, "No se pudo cargar tu historial.")
            else orders = parseOrders(response.body())
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: ClientDataException) {
            error = exception.message ?: "El historial contiene datos no válidos."
        } catch (_: Exception) {
            error = "No se pudo conectar con tu historial de compras."
        } finally {
            loading = false
        }
    }

    val statuses = listOf("Todos", "Pendiente", "En camino", "Entregado", "Cancelado")
    val visibleOrders = orders.filter { selectedStatus == "Todos" || it.status == selectedStatus }
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Historial de compras", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        if (error.isNotBlank()) ClientMessage(error, true)
        if (loading) {
            BoxedProgress("Cargando tus pedidos…")
        } else if (orders.isEmpty()) {
            Text("Aún no tienes pedidos.")
            Button(onClick = onCatalog) { Text("Ver catálogo") }
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(statuses) { status ->
                    if (status == selectedStatus) Button(onClick = { selectedStatus = status }) { Text(status) }
                    else OutlinedButton(onClick = { selectedStatus = status }) { Text(status) }
                }
            }
            if (visibleOrders.isEmpty()) Text("No tienes pedidos con ese estado.")
            else LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(visibleOrders, key = ClientOrder::id) { order ->
                    var expanded by remember(order.id) { mutableStateOf(false) }
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { expanded = !expanded },
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Text("Pedido #${order.id}", fontWeight = FontWeight.Bold)
                            Text("${order.date} · ${order.status}")
                            Text("Total: ${currency(order.total)}", fontWeight = FontWeight.SemiBold)
                            if (expanded) {
                                order.products.forEach { item ->
                                    val variant = listOfNotNull(
                                        item.size?.let { "Talla $it" },
                                        item.color?.let { "Color $it" }
                                    ).joinToString(" · ")
                                    Text("${item.name} × ${item.quantity} · ${currency(item.subtotal)}")
                                    if (variant.isNotBlank()) Text(variant, style = MaterialTheme.typography.bodySmall)
                                }
                                if (order.address.isNotBlank() || order.city.isNotBlank()) {
                                    Text("Entrega: ${listOf(order.address, order.city).filter(String::isNotBlank).joinToString(", ")}")
                                }
                                if (order.payment.isNotBlank()) Text("Método de pago: ${order.payment}")
                            }
                            Text(
                                if (expanded) "Toca para ocultar detalles" else "Toca para ver productos y entrega",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ClientProfileScreen(
    resumeKey: Int,
    onUnauthorized: () -> Unit,
    onCancel: () -> Unit
) {
    var profile by remember { mutableStateOf<ClientProfile?>(null) }
    var loading by remember { mutableStateOf(true) }
    var savingPhoto by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var selectedPhoto by remember { mutableStateOf<Uri?>(null) }
    var fullName by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var address by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    var showConfirmPassword by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(resumeKey) {
        loading = true
        error = ""
        try {
            val response = ApiClient.service.get("me")
            if (response.code() == 401) onUnauthorized()
            else if (!response.isSuccessful) error = apiError(response, "No se pudo cargar tu perfil.")
            else {
                val loadedProfile = response.body()?.takeIf(JsonElement::isJsonObject)
                    ?.asJsonObject?.get("user")?.takeIf(JsonElement::isJsonObject)?.asJsonObject
                if (loadedProfile == null) {
                    error = "La información de perfil recibida no está disponible."
                } else {
                    profile = ClientProfile.fromJson(loadedProfile)
                    fullName = profile?.name.orEmpty()
                    email = profile?.email.orEmpty()
                    phone = profile?.phone.orEmpty()
                    address = profile?.address.orEmpty()
                }
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: Exception) {
            error = "No se pudo conectar con tu perfil."
        } finally {
            loading = false
        }
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null && !savingPhoto) {
            selectedPhoto = uri
            error = ""
            message = ""
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                modifier = Modifier.size(42.dp),
                shape = CircleShape,
                color = Color(0xFFFFE4C7)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text("◉", color = Color(0xFFB85F25), fontWeight = FontWeight.Bold)
                }
            }
            Column {
                Text(
                    "Actualizar perfil",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Modifica tus datos personales",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (error.isNotBlank()) ClientMessage(error, true)
        if (message.isNotBlank()) ClientMessage(message, false)
        when {
            loading -> BoxedProgress("Cargando tu perfil…")
            profile == null -> Unit
            else -> {
                val user = profile!!
                Card(
                    border = BorderStroke(1.dp, Color(0xFFF1E4D8)),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFFFAF5)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        if (selectedPhoto != null) {
                            AsyncImage(
                                model = selectedPhoto,
                                contentDescription = "Vista previa de la foto de perfil",
                                modifier = Modifier.size(92.dp).clip(CircleShape),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            RemoteImage(
                                imagePath = user.photoPath,
                                contentDescription = "Foto de perfil",
                                modifier = Modifier.size(92.dp).clip(CircleShape),
                                contentScale = ContentScale.Crop,
                                cacheKey = user.photoPath
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                user.name.ifBlank { "Cliente" },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(user.email)
                            Text(user.phone.ifBlank { "Sin teléfono registrado" })
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                ProfileBadge(user.role)
                                ProfileBadge(user.status)
                            }
                            OutlinedButton(
                                onClick = { photoPicker.launch("image/*") },
                                enabled = !savingPhoto,
                                modifier = Modifier.padding(top = 4.dp)
                            ) {
                                if (savingPhoto) CircularProgressIndicator(Modifier.size(16.dp))
                                else Text("Cambiar foto")
                            }
                        }
                    }
                }

                ProfileTextField(
                    value = fullName,
                    onValueChange = { fullName = it.take(50) },
                    label = "Nombre completo",
                    placeholder = "Tu nombre completo"
                )
                ProfileTextField(
                    value = email,
                    onValueChange = { email = it.take(100) },
                    label = "Correo electrónico",
                    placeholder = "correo@ejemplo.com",
                    keyboardType = KeyboardType.Email
                )
                ProfileTextField(
                    value = phone,
                    onValueChange = { phone = it.take(10) },
                    label = "Teléfono",
                    placeholder = "Ej: 3001234567",
                    keyboardType = KeyboardType.Phone
                )
                ProfileTextField(
                    value = address,
                    onValueChange = { address = it.take(150) },
                    label = "Dirección",
                    placeholder = "Tu dirección"
                )
                ProfileTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = "Nueva contraseña",
                    placeholder = "Deja en blanco para no cambiar",
                    keyboardType = KeyboardType.Password,
                    visualTransformation = if (showPassword) VisualTransformation.None
                    else PasswordVisualTransformation(),
                    trailingAction = {
                        TextButton(onClick = { showPassword = !showPassword }) {
                            Text(if (showPassword) "Ocultar" else "Mostrar")
                        }
                    }
                )
                ProfileTextField(
                    value = confirmPassword,
                    onValueChange = { confirmPassword = it },
                    label = "Confirmar contraseña",
                    placeholder = "Repite la nueva contraseña",
                    keyboardType = KeyboardType.Password,
                    visualTransformation = if (showConfirmPassword) VisualTransformation.None
                    else PasswordVisualTransformation(),
                    trailingAction = {
                        TextButton(onClick = { showConfirmPassword = !showConfirmPassword }) {
                            Text(if (showConfirmPassword) "Ocultar" else "Mostrar")
                        }
                    }
                )

                Text(
                    "El servidor debe habilitar la actualización de datos personales para guardar nombre, correo, teléfono, dirección o contraseña.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = {
                        val current = profile
                        val hasProfileChanges = current == null ||
                            fullName.trim() != current.name ||
                                email.trim().lowercase() != current.email.lowercase() ||
                                phone != current.phone ||
                                address.trim() != current.address ||
                            password.isNotEmpty()
                        val validationError = if (hasProfileChanges) {
                            validateClientProfile(
                                fullName,
                                email,
                                phone,
                                address,
                                password,
                                confirmPassword
                            )
                        } else {
                            null
                        }
                        if (validationError != null) {
                            error = validationError
                            message = ""
                        } else if (!hasProfileChanges && selectedPhoto == null) {
                            error = ""
                            message = "No hay cambios para guardar."
                        } else {
                            scope.launch {
                                savingPhoto = true
                                error = ""
                                message = ""
                                var photoWasSaved = false
                                try {
                                    selectedPhoto?.let { uri ->
                                        val bytes = context.contentResolver.openInputStream(uri)?.use {
                                            it.readBytes()
                                        } ?: throw IllegalStateException()
                                        val mimeType = context.contentResolver.getType(uri) ?: "image/jpeg"
                                        val photo = MultipartBody.Part.createFormData(
                                            "foto",
                                            "perfil.${mimeType.substringAfter('/', "jpg")}",
                                            bytes.toRequestBody(mimeType.toMediaType())
                                        )
                                        val response = ApiClient.service.updateMyProfilePhoto(photo)
                                        if (response.code() == 401) {
                                            onUnauthorized()
                                            return@launch
                                        }
                                        if (!response.isSuccessful) {
                                            error = apiError(response, "No se pudo actualizar la foto.")
                                            return@launch
                                        }
                                        val photoPath = response.body()
                                            ?.takeIf(JsonElement::isJsonObject)
                                            ?.asJsonObject?.string("fotoPerfil")
                                        if (photoPath == null) {
                                            error = "El servidor no confirmó la actualización de la foto."
                                            return@launch
                                        }
                                        profile = profile?.copy(photoPath = photoPath)
                                        updateCachedUser(context, mapOf("fotoPerfil" to photoPath))
                                        selectedPhoto = null
                                        photoWasSaved = true
                                    }
                                    if (hasProfileChanges) {
                                        error = "El servidor disponible solo permite cambiar la foto de perfil. Los demás cambios no se enviaron."
                                        if (photoWasSaved) message =
                                            "La foto de perfil se actualizó correctamente."
                                    } else if (photoWasSaved) {
                                        message = "La foto de perfil se actualizó correctamente."
                                    }
                                } catch (exception: CancellationException) {
                                    throw exception
                                } catch (_: Exception) {
                                    error = "No se pudo guardar el cambio. Inténtalo de nuevo."
                                } finally {
                                    savingPhoto = false
                                }
                            }
                        }
                    },
                    enabled = !savingPhoto,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF8C42)),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Guardar cambios")
                }
                OutlinedButton(
                    onClick = onCancel,
                    enabled = !savingPhoto,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Cancelar")
                }
            }
        }
    }
}

@Composable
private fun ProfileBadge(label: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = Color.White
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
            color = Color(0xFFB85F25),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun ProfileTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    keyboardType: KeyboardType = KeyboardType.Text,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailingAction: (@Composable () -> Unit)? = null
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        visualTransformation = visualTransformation,
        trailingIcon = trailingAction
    )
}

private fun validateClientProfile(
    fullName: String,
    email: String,
    phone: String,
    address: String,
    password: String,
    confirmPassword: String
): String? {
    if (fullName.length > 50 ||
        !Regex("^[\\p{L}\\p{M}]+(?:[ .'-][\\p{L}\\p{M}]+)*$").matches(fullName.trim())
    ) {
        return "Ingresa un nombre válido con letras, espacios, apóstrofes o guiones."
    }
    if (email.length > 100 ||
        !Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$").matches(email.trim())
    ) {
        return "Ingresa un correo electrónico válido."
    }
    if (!Regex("^[0-9]{10}$").matches(phone)) {
        return "El teléfono debe tener exactamente 10 números, sin espacios ni símbolos."
    }
    if (address.isBlank() || address.length > 150) {
        return "Ingresa una dirección de hasta 150 caracteres."
    }
    if (password.isNotEmpty() || confirmPassword.isNotEmpty()) {
        if (password.isEmpty() || confirmPassword.isEmpty()) {
            return "Ingresa y confirma la nueva contraseña."
        }
        if (password.length < 6) {
            return "La contraseña debe tener al menos 6 caracteres."
        }
        if (password != confirmPassword) {
            return "Las contraseñas no coinciden."
        }
    }
    return null
}

private suspend fun updateCachedUser(context: android.content.Context, values: Map<String, String>) {
    val manager = TokenManager(context.applicationContext)
    val cached = manager.getUser()?.let { raw ->
        runCatching { JsonParser().parse(raw).asJsonObject }.getOrNull()
    } ?: return
    values.forEach { (key, value) -> cached.addProperty(key, value) }
    manager.saveUser(cached.toString())
}

@Composable
private fun ClientMessage(message: String, isError: Boolean) {
    val container = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer
    val foreground = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer
    Surface(color = container, shape = RoundedCornerShape(12.dp)) {
        Text(message, modifier = Modifier.fillMaxWidth().padding(12.dp), color = foreground)
    }
}

@Composable
private fun BoxedProgress(message: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        CircularProgressIndicator()
        Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
