# Документация DIUM

## Цель (Aim)

Сократить очереди в университетских кафе: дать студентам возможность оформить предзаказ с телефона, а заведениям — получать и обрабатывать заказы в одном месте.

## Задачи (Objectives)

1. Реализовать регистрацию и вход по номеру телефона с подтверждением через WhatsApp OTP и 2FA (TOTP).
2. Дать владельцам заведений управление меню, модификаторами и статусами заказов.
3. Реализовать предзаказ с оплатой через Kaspi и уведомлением владельца в WhatsApp.
4. Реализовать доставку заказов студентами-курьерами с кодами передачи и таймаутами этапов.
5. Реализовать внутренний кошелёк: оплата курьеров баллами и трата баллов клиентами.
6. Дать администратору инструменты контроля доставок, споров и кошельков.
7. Обеспечить защиту: rate limiting, JWT, проверка владения ресурсами.
8. Добавить мультиязычность интерфейса и поиск по заведениям и меню.

## Анализ конкурентов

> Таблица составлена по общеизвестной информации о сервисах; перед сдачей проверьте и дополните актуальными данными.

| | DIUM | Wolt / Glovo | Yandex Eats / Chocofood | Kaspi (витрина) | Очередь в кафе |
|---|---|---|---|---|---|
| Фокус на кампус университета | ✅ | ❌ | ❌ | ❌ | ✅ |
| Предзаказ к определённому времени | ✅ | частично | частично | ❌ | ❌ |
| Доставка силами студентов внутри кампуса | ✅ | ❌ (внешние курьеры) | ❌ | ❌ | ❌ |
| Комиссия для заведения | — | высокая | высокая | средняя | — |
| Оплата Kaspi | ✅ | ограниченно | ограниченно | ✅ | наличные/карта |
| Уведомления в WhatsApp | ✅ | ❌ | ❌ | ❌ | ❌ |
| Меню с модификаторами | ✅ | ✅ | ✅ | ограниченно | — |

**Вывод:** универсальные агрегаторы не знают специфики кампуса (перемены, корпуса, студенческая доставка), DIUM закрывает именно эту нишу.

## SWOT

| | Полезное | Вредное |
|---|---|---|
| **Внутреннее** | **S:** фокус на кампус; доставка студентами и баллы; 2FA и безопасность; WhatsApp-уведомления; чистая слоистая архитектура | **W:** нет UI (только REST API); зависимость от Green API и Kaspi-ссылок; оплата подтверждается вручную |
| **Внешнее** | **O:** масштабирование на другие вузы; партнёрства с кафе; расширение на пикап-боксы и лояльность | **T:** конкуренты с большими бюджетами; блокировка/лимиты WhatsApp API; низкая активность курьеров; регуляторные требования к платежам |

## Use-case диаграмма

Акторы: Клиент (студент), Курьер (студент), Владелец заведения, Администратор.

```mermaid
flowchart LR
    C([Клиент])
    K([Курьер])
    V([Владелец заведения])
    A([Администратор])

    subgraph DIUM
        UC1(Регистрация и вход, 2FA)
        UC2(Просмотр заведений и меню)
        UC3(Оформление заказа)
        UC4(Оплата через Kaspi / баллами)
        UC5(Принять и доставить заказ)
        UC6(Управление меню и модификаторами)
        UC7(Обработка заказов, статусы)
        UC8(Разбор проблем доставки)
        UC9(Управление кошельками)
        UC10(Назначение владельцев)
    end

    C --- UC1 & UC2 & UC3 & UC4
    K --- UC1 & UC5
    V --- UC1 & UC6 & UC7
    A --- UC1 & UC8 & UC9 & UC10
```

## ER-диаграмма

Источник: миграции `src/main/resources/db/migration`.

```mermaid
erDiagram
    USERS ||--o{ VENUES : owns
    USERS ||--o{ ORDERS : places
    VENUES ||--o{ ORDERS : receives
    VENUES ||--o{ PRODUCTS : has
    PRODUCTS ||--o{ MODIFIER_GROUPS : has
    MODIFIER_GROUPS ||--o{ MODIFIERS : has
    ORDERS ||--o{ ORDER_ITEMS : contains
    PRODUCTS ||--o{ ORDER_ITEMS : "ordered as"
    ORDER_ITEMS }o--o{ MODIFIERS : "order_item_modifiers"
    ORDERS ||--o| DELIVERIES : "delivered by"
    USERS ||--o{ DELIVERIES : "courier"
    DELIVERIES ||--o{ DELIVERY_ISSUES : has
    DELIVERIES ||--o{ DELIVERY_STATUS_HISTORY : logs
    USERS ||--o| WALLETS : has
    USERS ||--o{ WALLET_TRANSACTIONS : has

    USERS { bigint id PK
        string phone
        string role }
    VENUES { bigint id PK
        bigint owner_id FK
        string name }
    PRODUCTS { bigint id PK
        bigint venue_id FK
        string category }
    MODIFIER_GROUPS { bigint id PK
        bigint product_id FK }
    MODIFIERS { bigint id PK
        bigint group_id FK
        decimal price_delta }
    ORDERS { bigint id PK
        bigint user_id FK
        bigint venue_id FK
        string status }
    ORDER_ITEMS { bigint id PK
        bigint order_id FK
        bigint product_id FK }
    DELIVERIES { bigint id PK
        bigint order_id FK
        bigint courier_id FK }
    DELIVERY_ISSUES { bigint id PK
        bigint delivery_id FK }
    DELIVERY_STATUS_HISTORY { bigint id PK
        bigint delivery_id FK }
    WALLETS { bigint user_id PK
        bigint balance }
    WALLET_TRANSACTIONS { bigint id PK
        bigint user_id FK }
```
