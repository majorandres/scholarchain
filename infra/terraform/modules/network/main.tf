# Network: VPC in two (or more) AZs. Public subnets hold only the NAT gateway (and an ALB if the
# fallback ingress is ever used). Application and data subnets are private. Data subnets have no
# internet route at all. Security groups are chained by service role.

terraform {
  required_version = ">= 1.11.0, < 2.0.0"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.73"
    }
  }
}

locals {
  az_count = length(var.azs)

  # The EMR service role policy (AmazonEMRServicePolicy_v2) only acts on network resources that
  # carry this tag.
  emr_tag = { "for-use-with-amazon-emr-managed-policies" = "true" }
}

resource "aws_vpc" "this" {
  cidr_block           = var.vpc_cidr
  enable_dns_support   = true
  enable_dns_hostnames = true

  tags = merge(local.emr_tag, { Name = "${var.name_prefix}-vpc" })
}

# The default security group is emptied so nothing can use it by accident.
resource "aws_default_security_group" "this" {
  vpc_id = aws_vpc.this.id

  tags = { Name = "${var.name_prefix}-default-deny" }
}

resource "aws_internet_gateway" "this" {
  vpc_id = aws_vpc.this.id

  tags = { Name = "${var.name_prefix}-igw" }
}

# ---- Subnets ---------------------------------------------------------------------------------

resource "aws_subnet" "public" {
  count = local.az_count

  vpc_id                  = aws_vpc.this.id
  availability_zone       = var.azs[count.index]
  cidr_block              = cidrsubnet(var.vpc_cidr, 4, count.index)
  map_public_ip_on_launch = false

  tags = { Name = "${var.name_prefix}-public-${var.azs[count.index]}", tier = "public" }
}

resource "aws_subnet" "app" {
  count = local.az_count

  vpc_id            = aws_vpc.this.id
  availability_zone = var.azs[count.index]
  cidr_block        = cidrsubnet(var.vpc_cidr, 4, count.index + 2)

  tags = merge(local.emr_tag, { Name = "${var.name_prefix}-app-${var.azs[count.index]}", tier = "app" })
}

resource "aws_subnet" "data" {
  count = local.az_count

  vpc_id            = aws_vpc.this.id
  availability_zone = var.azs[count.index]
  cidr_block        = cidrsubnet(var.vpc_cidr, 4, count.index + 4)

  tags = { Name = "${var.name_prefix}-data-${var.azs[count.index]}", tier = "data" }
}

# ---- NAT (single, one AZ: a stated trade-off; see README) ------------------------------------

resource "aws_eip" "nat" {
  count = var.nat_enabled ? 1 : 0

  domain = "vpc"

  tags = { Name = "${var.name_prefix}-nat" }
}

resource "aws_nat_gateway" "this" {
  count = var.nat_enabled ? 1 : 0

  allocation_id = aws_eip.nat[0].id
  subnet_id     = aws_subnet.public[0].id

  tags = { Name = "${var.name_prefix}-nat" }

  depends_on = [aws_internet_gateway.this]
}

# ---- Route tables ----------------------------------------------------------------------------

resource "aws_route_table" "public" {
  vpc_id = aws_vpc.this.id

  tags = { Name = "${var.name_prefix}-public" }
}

resource "aws_route" "public_internet" {
  route_table_id         = aws_route_table.public.id
  destination_cidr_block = "0.0.0.0/0"
  gateway_id             = aws_internet_gateway.this.id
}

resource "aws_route_table_association" "public" {
  count = local.az_count

  subnet_id      = aws_subnet.public[count.index].id
  route_table_id = aws_route_table.public.id
}

resource "aws_route_table" "app" {
  vpc_id = aws_vpc.this.id

  tags = { Name = "${var.name_prefix}-app" }
}

resource "aws_route" "app_egress" {
  count = var.nat_enabled ? 1 : 0

  route_table_id         = aws_route_table.app.id
  destination_cidr_block = "0.0.0.0/0"
  nat_gateway_id         = aws_nat_gateway.this[0].id
}

resource "aws_route_table_association" "app" {
  count = local.az_count

  subnet_id      = aws_subnet.app[count.index].id
  route_table_id = aws_route_table.app.id
}

# Data subnets: no default route. They reach S3 and DynamoDB only through gateway endpoints.
resource "aws_route_table" "data" {
  vpc_id = aws_vpc.this.id

  tags = { Name = "${var.name_prefix}-data" }
}

resource "aws_route_table_association" "data" {
  count = local.az_count

  subnet_id      = aws_subnet.data[count.index].id
  route_table_id = aws_route_table.data.id
}

# ---- Gateway endpoints (free) ----------------------------------------------------------------

resource "aws_vpc_endpoint" "s3" {
  vpc_id            = aws_vpc.this.id
  service_name      = "com.amazonaws.${var.region}.s3"
  vpc_endpoint_type = "Gateway"
  route_table_ids   = [aws_route_table.app.id, aws_route_table.data.id]

  tags = { Name = "${var.name_prefix}-s3-gw" }
}

resource "aws_vpc_endpoint" "dynamodb" {
  vpc_id            = aws_vpc.this.id
  service_name      = "com.amazonaws.${var.region}.dynamodb"
  vpc_endpoint_type = "Gateway"
  route_table_ids   = [aws_route_table.app.id, aws_route_table.data.id]

  tags = { Name = "${var.name_prefix}-dynamodb-gw" }
}

# ---- Interface endpoints (optional, billed per AZ-hour; none by default) ---------------------

resource "aws_security_group" "endpoints" {
  count = length(var.interface_endpoints) > 0 ? 1 : 0

  name        = "${var.name_prefix}-vpce"
  description = "Interface endpoint ENIs: HTTPS from the application security groups only"
  vpc_id      = aws_vpc.this.id

  tags = { Name = "${var.name_prefix}-vpce" }
}

resource "aws_vpc_endpoint" "interface" {
  for_each = toset(var.interface_endpoints)

  vpc_id              = aws_vpc.this.id
  service_name        = "com.amazonaws.${var.region}.${each.value}"
  vpc_endpoint_type   = "Interface"
  subnet_ids          = aws_subnet.app[*].id
  security_group_ids  = [aws_security_group.endpoints[0].id]
  private_dns_enabled = true

  tags = { Name = "${var.name_prefix}-${each.value}" }
}

resource "aws_vpc_security_group_ingress_rule" "endpoints_from_api" {
  count = length(var.interface_endpoints) > 0 ? 1 : 0

  security_group_id            = aws_security_group.endpoints[0].id
  referenced_security_group_id = aws_security_group.api.id
  ip_protocol                  = "tcp"
  from_port                    = 443
  to_port                      = 443
  description                  = "HTTPS from api tasks"
}

resource "aws_vpc_security_group_ingress_rule" "endpoints_from_worker" {
  count = length(var.interface_endpoints) > 0 ? 1 : 0

  security_group_id            = aws_security_group.endpoints[0].id
  referenced_security_group_id = aws_security_group.worker.id
  ip_protocol                  = "tcp"
  from_port                    = 443
  to_port                      = 443
  description                  = "HTTPS from worker tasks"
}

# ---- Security groups chained by role ---------------------------------------------------------
# vpclink -> api -> neptune <- worker, loader ; emr_master/emr_core/emr_service chained for EMR.
# No rule uses a broad CIDR for inbound traffic. The only CIDR rules are HTTPS egress (443) to
# reach AWS and model-provider APIs through the NAT gateway.

resource "aws_security_group" "vpclink" {
  name        = "${var.name_prefix}-vpclink"
  description = "API Gateway VPC link ENIs"
  vpc_id      = aws_vpc.this.id

  tags = { Name = "${var.name_prefix}-vpclink" }
}

resource "aws_security_group" "api" {
  name        = "${var.name_prefix}-api"
  description = "api service tasks"
  vpc_id      = aws_vpc.this.id

  tags = { Name = "${var.name_prefix}-api" }
}

resource "aws_security_group" "worker" {
  name        = "${var.name_prefix}-worker"
  description = "worker service tasks"
  vpc_id      = aws_vpc.this.id

  tags = { Name = "${var.name_prefix}-worker" }
}

resource "aws_security_group" "loader" {
  name        = "${var.name_prefix}-loader"
  description = "loader tasks that bulk-load Neptune"
  vpc_id      = aws_vpc.this.id

  tags = { Name = "${var.name_prefix}-loader" }
}

resource "aws_security_group" "neptune" {
  name        = "${var.name_prefix}-neptune"
  description = "Neptune cluster: reachable only from api, worker, loader"
  vpc_id      = aws_vpc.this.id

  tags = { Name = "${var.name_prefix}-neptune" }
}

resource "aws_vpc_security_group_egress_rule" "vpclink_to_api" {
  security_group_id            = aws_security_group.vpclink.id
  referenced_security_group_id = aws_security_group.api.id
  ip_protocol                  = "tcp"
  from_port                    = var.api_port
  to_port                      = var.api_port
  description                  = "VPC link to api tasks"
}

resource "aws_vpc_security_group_ingress_rule" "api_from_vpclink" {
  security_group_id            = aws_security_group.api.id
  referenced_security_group_id = aws_security_group.vpclink.id
  ip_protocol                  = "tcp"
  from_port                    = var.api_port
  to_port                      = var.api_port
  description                  = "From the API Gateway VPC link only"
}

resource "aws_vpc_security_group_egress_rule" "api_https" {
  security_group_id = aws_security_group.api.id
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "tcp"
  from_port         = 443
  to_port           = 443
  description       = "HTTPS to AWS APIs and model providers (through NAT)"
}

resource "aws_vpc_security_group_egress_rule" "worker_https" {
  security_group_id = aws_security_group.worker.id
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "tcp"
  from_port         = 443
  to_port           = 443
  description       = "HTTPS to AWS APIs and model providers (through NAT)"
}

resource "aws_vpc_security_group_egress_rule" "loader_https" {
  security_group_id = aws_security_group.loader.id
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "tcp"
  from_port         = 443
  to_port           = 443
  description       = "HTTPS to AWS APIs (through NAT)"
}

resource "aws_vpc_security_group_egress_rule" "to_neptune" {
  for_each = {
    api    = aws_security_group.api.id
    worker = aws_security_group.worker.id
    loader = aws_security_group.loader.id
  }

  security_group_id            = each.value
  referenced_security_group_id = aws_security_group.neptune.id
  ip_protocol                  = "tcp"
  from_port                    = var.neptune_port
  to_port                      = var.neptune_port
  description                  = "To Neptune"
}

resource "aws_vpc_security_group_ingress_rule" "neptune_from" {
  for_each = {
    api    = aws_security_group.api.id
    worker = aws_security_group.worker.id
    loader = aws_security_group.loader.id
  }

  security_group_id            = aws_security_group.neptune.id
  referenced_security_group_id = each.value
  ip_protocol                  = "tcp"
  from_port                    = var.neptune_port
  to_port                      = var.neptune_port
  description                  = "From ${each.key}"
}

# The Neptune bulk loader reads from S3 using the cluster's own ENIs, so the Neptune group needs
# HTTPS egress to S3. It goes through the S3 gateway endpoint, scoped to its managed prefix list.
resource "aws_vpc_security_group_egress_rule" "neptune_to_s3" {
  security_group_id = aws_security_group.neptune.id
  prefix_list_id    = aws_vpc_endpoint.s3.prefix_list_id
  ip_protocol       = "tcp"
  from_port         = 443
  to_port           = 443
  description       = "HTTPS to S3 through the gateway endpoint (Neptune bulk load)"

  tags = { Name = "${var.name_prefix}-neptune-to-s3" }
}

# ---- EMR security groups (managed-SG form needed for private-subnet clusters) ----------------

resource "aws_security_group" "emr_master" {
  name        = "${var.name_prefix}-emr-master"
  description = "EMR primary node"
  vpc_id      = aws_vpc.this.id

  revoke_rules_on_delete = true

  tags = merge(local.emr_tag, { Name = "${var.name_prefix}-emr-master" })
}

resource "aws_security_group" "emr_core" {
  name        = "${var.name_prefix}-emr-core"
  description = "EMR core and task nodes"
  vpc_id      = aws_vpc.this.id

  revoke_rules_on_delete = true

  tags = merge(local.emr_tag, { Name = "${var.name_prefix}-emr-core" })
}

resource "aws_security_group" "emr_service" {
  name        = "${var.name_prefix}-emr-service"
  description = "EMR service access for private subnets"
  vpc_id      = aws_vpc.this.id

  revoke_rules_on_delete = true

  tags = merge(local.emr_tag, { Name = "${var.name_prefix}-emr-service" })
}

resource "aws_vpc_security_group_ingress_rule" "emr_master_self" {
  security_group_id            = aws_security_group.emr_master.id
  referenced_security_group_id = aws_security_group.emr_master.id
  ip_protocol                  = "-1"
  description                  = "Node to node within the primary group"
}

resource "aws_vpc_security_group_ingress_rule" "emr_master_from_core" {
  security_group_id            = aws_security_group.emr_master.id
  referenced_security_group_id = aws_security_group.emr_core.id
  ip_protocol                  = "-1"
  description                  = "Core and task nodes to primary"
}

resource "aws_vpc_security_group_ingress_rule" "emr_core_self" {
  security_group_id            = aws_security_group.emr_core.id
  referenced_security_group_id = aws_security_group.emr_core.id
  ip_protocol                  = "-1"
  description                  = "Node to node within the core group"
}

resource "aws_vpc_security_group_ingress_rule" "emr_core_from_master" {
  security_group_id            = aws_security_group.emr_core.id
  referenced_security_group_id = aws_security_group.emr_master.id
  ip_protocol                  = "-1"
  description                  = "Primary to core and task nodes"
}

resource "aws_vpc_security_group_ingress_rule" "emr_master_from_service" {
  security_group_id            = aws_security_group.emr_master.id
  referenced_security_group_id = aws_security_group.emr_service.id
  ip_protocol                  = "tcp"
  from_port                    = 8443
  to_port                      = 8443
  description                  = "EMR service access"
}

resource "aws_vpc_security_group_ingress_rule" "emr_core_from_service" {
  security_group_id            = aws_security_group.emr_core.id
  referenced_security_group_id = aws_security_group.emr_service.id
  ip_protocol                  = "tcp"
  from_port                    = 8443
  to_port                      = 8443
  description                  = "EMR service access"
}

resource "aws_vpc_security_group_ingress_rule" "emr_service_from_master" {
  security_group_id            = aws_security_group.emr_service.id
  referenced_security_group_id = aws_security_group.emr_master.id
  ip_protocol                  = "tcp"
  from_port                    = 9443
  to_port                      = 9443
  description                  = "Primary node to the service-access group"
}

resource "aws_vpc_security_group_egress_rule" "emr_service_to_master" {
  security_group_id            = aws_security_group.emr_service.id
  referenced_security_group_id = aws_security_group.emr_master.id
  ip_protocol                  = "tcp"
  from_port                    = 8443
  to_port                      = 8443
  description                  = "Service access to primary"
}

resource "aws_vpc_security_group_egress_rule" "emr_service_to_core" {
  security_group_id            = aws_security_group.emr_service.id
  referenced_security_group_id = aws_security_group.emr_core.id
  ip_protocol                  = "tcp"
  from_port                    = 8443
  to_port                      = 8443
  description                  = "Service access to core and task nodes"
}

# Decision K14: the documented private-subnet rule "primary outbound TCP 9443 to the service access group" was missing.
resource "aws_vpc_security_group_egress_rule" "emr_master_to_service" {
  security_group_id            = aws_security_group.emr_master.id
  referenced_security_group_id = aws_security_group.emr_service.id
  ip_protocol                  = "tcp"
  from_port                    = 9443
  to_port                      = 9443
  description                  = "Primary node to the service-access group"
}

# Decision K14: the EMR Management Guide (EMR-managed security groups, core and task in private subnets, "Editing outbound rules")
# lists outbound TCP 9443 to the service access group as a minimum for releases 7.x and earlier.
resource "aws_vpc_security_group_egress_rule" "emr_core_to_service" {
  security_group_id            = aws_security_group.emr_core.id
  referenced_security_group_id = aws_security_group.emr_service.id
  ip_protocol                  = "tcp"
  from_port                    = 9443
  to_port                      = 9443
  description                  = "Core and task nodes to the service-access group"
}

resource "aws_vpc_security_group_egress_rule" "emr_master_https" {
  security_group_id = aws_security_group.emr_master.id
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "tcp"
  from_port         = 443
  to_port           = 443
  description       = "HTTPS (package repositories, AWS APIs) through NAT or the S3 gateway endpoint"
}

resource "aws_vpc_security_group_egress_rule" "emr_core_https" {
  security_group_id = aws_security_group.emr_core.id
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "tcp"
  from_port         = 443
  to_port           = 443
  description       = "HTTPS (package repositories, AWS APIs) through NAT or the S3 gateway endpoint"
}

resource "aws_vpc_security_group_egress_rule" "emr_master_to_core" {
  security_group_id            = aws_security_group.emr_master.id
  referenced_security_group_id = aws_security_group.emr_core.id
  ip_protocol                  = "-1"
  description                  = "Primary to core and task nodes"
}

resource "aws_vpc_security_group_egress_rule" "emr_core_to_master" {
  security_group_id            = aws_security_group.emr_core.id
  referenced_security_group_id = aws_security_group.emr_master.id
  ip_protocol                  = "-1"
  description                  = "Core and task nodes to primary"
}

resource "aws_vpc_security_group_egress_rule" "emr_master_self" {
  security_group_id            = aws_security_group.emr_master.id
  referenced_security_group_id = aws_security_group.emr_master.id
  ip_protocol                  = "-1"
  description                  = "Within the primary group"
}

resource "aws_vpc_security_group_egress_rule" "emr_core_self" {
  security_group_id            = aws_security_group.emr_core.id
  referenced_security_group_id = aws_security_group.emr_core.id
  ip_protocol                  = "-1"
  description                  = "Within the core group"
}
