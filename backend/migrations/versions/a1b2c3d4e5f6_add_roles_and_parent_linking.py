"""Add role to users and parent linking to trusted_contacts

Revision ID: a1b2c3d4e5f6
Revises: f76eab30b388
Create Date: 2026-11-28 18:50:00.000000

"""
from alembic import op
import sqlalchemy as sa

# revision identifiers, used by Alembic.
revision = 'a1b2c3d4e5f6'
down_revision = 'f76eab30b388'
branch_labels = None
depends_on = None

def upgrade():
    with op.batch_alter_table('users', schema=None) as batch_op:
        batch_op.add_column(sa.Column('role', sa.String(length=20), server_default='USER', nullable=False))

    with op.batch_alter_table('trusted_contacts', schema=None) as batch_op:
        batch_op.add_column(sa.Column('parent_user_id', sa.Integer(), nullable=True))
        batch_op.add_column(sa.Column('invite_code', sa.String(length=32), nullable=True))
        batch_op.create_index(batch_op.f('ix_trusted_contacts_parent_user_id'), ['parent_user_id'], unique=False)
        batch_op.create_index(batch_op.f('ix_trusted_contacts_invite_code'), ['invite_code'], unique=True)
        batch_op.create_foreign_key('fk_trusted_contacts_parent_user', 'users', ['parent_user_id'], ['id'], ondelete='SET NULL')

def downgrade():
    with op.batch_alter_table('trusted_contacts', schema=None) as batch_op:
        batch_op.drop_constraint('fk_trusted_contacts_parent_user', type_='foreignkey')
        batch_op.drop_index(batch_op.f('ix_trusted_contacts_invite_code'))
        batch_op.drop_index(batch_op.f('ix_trusted_contacts_parent_user_id'))
        batch_op.drop_column('invite_code')
        batch_op.drop_column('parent_user_id')

    with op.batch_alter_table('users', schema=None) as batch_op:
        batch_op.drop_column('role')
